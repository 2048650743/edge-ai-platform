package main

import (
	"bufio"
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

type ctxKey int

const (
	ctxKeyTarget ctxKey = iota
	ctxKeyRoute
	ctxKeyRequestID
)

// Gateway 是 Go 版 API 网关：路由、负载均衡、CORS、可信头治理、请求追踪透传。
type Gateway struct {
	cfg            *Config
	routes         []*compiledRoute
	resolver       Resolver
	overrides      map[string]*url.URL // UPSTREAM_* 环境变量，优先级最高
	staticFallback map[string]*url.URL // Nacos 故障时的 DNS 兜底
	internalToken  string
	log            *slog.Logger
	proxy          *httputil.ReverseProxy
	transport      *http.Transport
	startedAt      time.Time
	fallbackWarn   sync.Map
}

func NewGateway(cfg *Config, logger *slog.Logger) (*Gateway, error) {
	routes, err := compileRoutes(cfg.Routes)
	if err != nil {
		return nil, err
	}

	staticFallback := make(map[string]*url.URL, len(cfg.Upstreams))
	for name, raw := range cfg.Upstreams {
		u, err := parseFixedURL(raw)
		if err != nil {
			return nil, fmt.Errorf("static upstream %q: %w", name, err)
		}
		staticFallback[name] = u
	}

	overrides, err := upstreamOverridesFromEnv()
	if err != nil {
		return nil, err
	}

	var resolver Resolver
	if cfg.Discovery.Enabled {
		r, err := newNacosResolver(cfg.Discovery, logger)
		if err != nil {
			return nil, err
		}
		resolver = r
	} else {
		resolver = newStaticResolver(staticFallback)
	}

	token := ""
	if cfg.Trusted.InternalTokenEnv != "" {
		token = strings.TrimSpace(os.Getenv(cfg.Trusted.InternalTokenEnv))
	}
	if token == "" {
		logger.Warn("internal token is empty; agent routes will be rejected downstream",
			"env", cfg.Trusted.InternalTokenEnv)
	}

	g := &Gateway{
		cfg:            cfg,
		routes:         routes,
		resolver:       resolver,
		overrides:      overrides,
		staticFallback: staticFallback,
		internalToken:  token,
		log:            logger,
		startedAt:      time.Now(),
	}

	g.transport = &http.Transport{
		Proxy:                 http.ProxyFromEnvironment,
		DialContext:           (&net.Dialer{Timeout: 10 * time.Second, KeepAlive: 30 * time.Second}).DialContext,
		MaxIdleConns:          256,
		MaxIdleConnsPerHost:   64,
		IdleConnTimeout:       90 * time.Second,
		TLSHandshakeTimeout:   10 * time.Second,
		ExpectContinueTimeout: time.Second,
	}

	g.proxy = &httputil.ReverseProxy{
		Rewrite:        g.rewrite,
		Transport:      g.transport,
		FlushInterval:  -1, // SSE（/api/agent/diagnosis/stream）逐块下发，不缓冲
		ModifyResponse: g.modifyResponse,
		ErrorHandler:   g.proxyError,
	}
	return g, nil
}

func (g *Gateway) Close() {
	g.transport.CloseIdleConnections()
}

func (g *Gateway) rewrite(pr *httputil.ProxyRequest) {
	target, _ := pr.In.Context().Value(ctxKeyTarget).(*url.URL)
	if target == nil {
		return
	}
	// 这里不能调用 pr.SetURL：它会把 target.Path 与原始路径再拼一次。
	// 目标路径已在 ServeHTTP 中完成重写，直接覆盖即可。
	out := pr.Out.URL
	out.Scheme = target.Scheme
	out.Host = target.Host
	out.Path = target.Path
	out.RawPath = target.RawPath
	out.RawQuery = target.RawQuery

	// 等价于 Spring 的 PreserveHostHeader：下游看到的 Host 仍是客户端访问的 Host。
	pr.Out.Host = pr.In.Host
	pr.SetXForwarded()
	if _, port, err := net.SplitHostPort(pr.In.Host); err == nil {
		pr.Out.Header.Set("X-Forwarded-Port", port)
	} else if pr.In.TLS != nil {
		pr.Out.Header.Set("X-Forwarded-Port", "443")
	} else {
		pr.Out.Header.Set("X-Forwarded-Port", "80")
	}
}

func (g *Gateway) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	start := time.Now()
	rec := &responseRecorder{ResponseWriter: w, status: http.StatusOK}
	routeID, upstream := "", ""
	defer func() { g.logAccess(r, rec, start, routeID, upstream) }()

	reqID := ensureRequestID(r)
	rec.Header().Set("X-Request-Id", reqID)
	r.Header.Set("X-Request-Id", reqID)
	r.Header.Set("Traceparent", ensureTraceparent(r.Header.Get("Traceparent")))

	// 可信头治理：外部传入的一律剥离，agent 路由注入网关持有的内部令牌。
	r.Header.Del(g.cfg.Trusted.InternalTokenHeader)
	r.Header.Del(g.cfg.Trusted.TenantHeader)
	if g.internalToken != "" && g.pathNeedsInternalToken(r.URL.Path) {
		r.Header.Set(g.cfg.Trusted.InternalTokenHeader, g.internalToken)
	}

	if !g.handleCORS(rec, r) {
		return
	}
	if g.serveLocal(rec, r) {
		return
	}

	rc := g.matchRoute(r.URL.Path)
	if rc == nil {
		writeJSON(rec, http.StatusNotFound, map[string]string{
			"error": "no route",
			"path":  r.URL.Path,
		})
		return
	}
	routeID = rc.cfg.ID

	base, err := g.pickUpstream(r.Context(), rc)
	if err != nil {
		g.log.Error("no upstream available", "route", rc.cfg.ID, "path", r.URL.Path, "error", err)
		writeJSON(rec, http.StatusBadGateway, map[string]string{
			"error":  "no_upstream",
			"route":  rc.cfg.ID,
			"detail": err.Error(),
		})
		return
	}
	upstream = base.String()

	target := *base
	target.Path, target.RawPath = joinUpstreamPath(base.Path, rewriteRequestPath(rc.cfg, r.URL.Path))
	target.RawQuery = r.URL.RawQuery

	ctx := context.WithValue(r.Context(), ctxKeyTarget, &target)
	ctx = context.WithValue(ctx, ctxKeyRoute, rc)
	ctx = context.WithValue(ctx, ctxKeyRequestID, reqID)
	g.proxy.ServeHTTP(rec, r.WithContext(ctx))
}

func (g *Gateway) modifyResponse(resp *http.Response) error {
	// X-Request-Id 已由 responseRecorder 写入；这里清掉上游可能回传的同名头，
	// 避免 ReverseProxy 用 Add 合并出重复值。
	resp.Header.Del("X-Request-Id")
	return nil
}

func (g *Gateway) proxyError(w http.ResponseWriter, r *http.Request, err error) {
	if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
		g.log.Warn("client canceled request", "path", r.URL.Path, "error", err)
		return
	}
	routeID := ""
	if rc, ok := r.Context().Value(ctxKeyRoute).(*compiledRoute); ok {
		routeID = rc.cfg.ID
	}
	target := ""
	if u, ok := r.Context().Value(ctxKeyTarget).(*url.URL); ok {
		target = u.String()
	}
	g.log.Error("upstream request failed",
		"route", routeID, "upstream", target, "path", r.URL.Path, "error", err)
	writeJSON(w, http.StatusBadGateway, map[string]string{
		"error": "upstream_unavailable",
		"route": routeID,
	})
}

func (g *Gateway) matchRoute(path string) *compiledRoute {
	for _, rc := range g.routes {
		for _, pattern := range rc.patterns {
			if matchPath(pattern, path) {
				return rc
			}
		}
	}
	return nil
}

func (g *Gateway) pickUpstream(ctx context.Context, rc *compiledRoute) (*url.URL, error) {
	if rc.upstream.fixed != nil {
		return rc.upstream.fixed, nil
	}
	service := rc.upstream.service
	if u, ok := g.overrides[service]; ok {
		return u, nil
	}

	urls, err := g.resolver.Resolve(ctx, service)
	if err != nil {
		if u, ok := g.staticFallback[service]; ok {
			if _, loaded := g.fallbackWarn.LoadOrStore(service, time.Now()); !loaded {
				g.log.Warn("service discovery failed, falling back to static upstream",
					"service", service, "upstream", u.String(), "error", err)
			}
			return u, nil
		}
		return nil, err
	}
	if len(urls) == 0 {
		return nil, fmt.Errorf("no instances for service %q", service)
	}
	n := rc.rr.Add(1) - 1
	return urls[n%uint64(len(urls))], nil
}

func (g *Gateway) pathNeedsInternalToken(path string) bool {
	for _, prefix := range g.cfg.Trusted.InternalTokenRoutes {
		if strings.HasPrefix(path, prefix) {
			return true
		}
	}
	return false
}

func (g *Gateway) handleCORS(w http.ResponseWriter, r *http.Request) bool {
	origin := r.Header.Get("Origin")
	if origin == "" {
		return true
	}
	preflight := r.Method == http.MethodOptions && r.Header.Get("Access-Control-Request-Method") != ""

	if !g.originAllowed(origin) {
		if preflight {
			writeJSON(w, http.StatusForbidden, map[string]string{
				"error":  "cors_origin_denied",
				"origin": origin,
			})
			return false
		}
		return true // 非预检请求交给浏览器拦截，与 Spring 行为一致
	}

	h := w.Header()
	h.Set("Access-Control-Allow-Origin", origin)
	h.Add("Vary", "Origin")
	if g.cfg.CORS.AllowCredentials {
		h.Set("Access-Control-Allow-Credentials", "true")
	}

	if !preflight {
		return true
	}
	h.Set("Access-Control-Allow-Methods", r.Header.Get("Access-Control-Request-Method"))
	if requested := r.Header.Get("Access-Control-Request-Headers"); requested != "" {
		h.Set("Access-Control-Allow-Headers", requested)
		h.Add("Vary", "Access-Control-Request-Headers")
	}
	h.Set("Access-Control-Max-Age", strconv.Itoa(g.cfg.CORS.MaxAgeSec))
	h.Add("Vary", "Access-Control-Request-Method")
	w.WriteHeader(http.StatusNoContent)
	return false
}

func (g *Gateway) originAllowed(origin string) bool {
	for _, pattern := range g.cfg.CORS.AllowedOriginPatterns {
		if matchOriginPattern(pattern, origin) {
			return true
		}
	}
	return false
}

// serveLocal 处理网关自身的端点，其余请求全部走代理。
// 注意 /health 仍按 Spring 配置代理到 case-service，不在这里拦截。
func (g *Gateway) serveLocal(w http.ResponseWriter, r *http.Request) bool {
	switch r.URL.Path {
	case "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness":
		if r.Method != http.MethodGet && r.Method != http.MethodHead {
			writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
			return true
		}
		writeJSON(w, http.StatusOK, map[string]any{
			"status":         "UP",
			"service":        "api-gateway",
			"implementation": "go",
			"discovery":      g.resolver.Describe(),
			"uptimeSec":      int(time.Since(g.startedAt).Seconds()),
		})
		return true
	case "/actuator/info":
		writeJSON(w, http.StatusOK, map[string]string{
			"app":            "api-gateway",
			"implementation": "go",
			"version":        version,
			"go":             runtimeVersion(),
		})
		return true
	case "/actuator/gateway/routes":
		g.serveRoutes(w)
		return true
	}
	return false
}

type routeView struct {
	ID          string   `json:"id"`
	Paths       []string `json:"paths"`
	Upstream    string   `json:"upstream"`
	StripPrefix string   `json:"stripPrefix,omitempty"`
	AddPrefix   string   `json:"addPrefix,omitempty"`
	WebSocket   bool     `json:"websocket,omitempty"`
}

func (g *Gateway) serveRoutes(w http.ResponseWriter) {
	views := make([]routeView, 0, len(g.routes))
	for _, rc := range g.routes {
		views = append(views, routeView{
			ID:          rc.cfg.ID,
			Paths:       rc.cfg.Paths,
			Upstream:    rc.cfg.Upstream,
			StripPrefix: rc.cfg.StripPrefix,
			AddPrefix:   rc.cfg.AddPrefix,
			WebSocket:   rc.cfg.WebSocket,
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"count":     len(views),
		"discovery": g.resolver.Describe(),
		"routes":    views,
	})
}

func (g *Gateway) logAccess(r *http.Request, rec *responseRecorder, start time.Time, routeID, upstream string) {
	status := rec.status
	if rec.hijacked && status == http.StatusOK {
		status = http.StatusSwitchingProtocols
	}
	attrs := []any{
		"method", r.Method,
		"path", r.URL.RequestURI(),
		"status", status,
		"duration_ms", time.Since(start).Milliseconds(),
		"bytes", rec.bytes,
		"remote", clientIP(r),
		"route", routeID,
	}
	if upstream != "" {
		attrs = append(attrs, "upstream", upstream)
	}
	if id, ok := r.Context().Value(ctxKeyRequestID).(string); ok && id != "" {
		attrs = append(attrs, "request_id", id)
	}
	switch {
	case status >= 500:
		g.log.Error("access", attrs...)
	case status >= 400:
		g.log.Warn("access", attrs...)
	default:
		g.log.Info("access", attrs...)
	}
}

type responseRecorder struct {
	http.ResponseWriter
	status      int
	bytes       int64
	wroteHeader bool
	hijacked    bool
}

func (r *responseRecorder) WriteHeader(code int) {
	if !r.wroteHeader {
		r.status = code
		r.wroteHeader = true
	}
	r.ResponseWriter.WriteHeader(code)
}

func (r *responseRecorder) Write(b []byte) (int, error) {
	if !r.wroteHeader {
		r.WriteHeader(http.StatusOK)
	}
	n, err := r.ResponseWriter.Write(b)
	r.bytes += int64(n)
	return n, err
}

// Unwrap 让 http.ResponseController 能继续取到 Flush / Hijack（WebSocket 必需）。
func (r *responseRecorder) Unwrap() http.ResponseWriter { return r.ResponseWriter }

func (r *responseRecorder) Flush() {
	if f, ok := r.ResponseWriter.(http.Flusher); ok {
		f.Flush()
	}
}

func (r *responseRecorder) Hijack() (net.Conn, *bufio.ReadWriter, error) {
	h, ok := r.ResponseWriter.(http.Hijacker)
	if !ok {
		return nil, nil, fmt.Errorf("response writer does not support hijacking")
	}
	r.hijacked = true
	return h.Hijack()
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	body, err := json.Marshal(payload)
	if err != nil {
		http.Error(w, `{"error":"internal_error"}`, http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_, _ = w.Write(body)
}

func clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		return r.RemoteAddr
	}
	return host
}

var traceparentRe = regexp.MustCompile(`^([0-9a-f]{2})-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$`)

// ensureTraceparent 保留合法的 W3C traceparent，否则生成一个新的。
// 网关不导出自己的 span，但下游（OTel Java Agent / Python）会把它当成父上下文，
// 因此 Jaeger 里仍能看到同一条 trace 贯穿 gateway → auth → case → ai。
func ensureTraceparent(in string) string {
	in = strings.ToLower(strings.TrimSpace(in))
	if m := traceparentRe.FindStringSubmatch(in); m != nil {
		zeroTrace := strings.Repeat("0", 32)
		zeroSpan := strings.Repeat("0", 16)
		if m[1] != "ff" && m[2] != zeroTrace && m[3] != zeroSpan {
			return in
		}
	}
	return "00-" + randomHex(16) + "-" + randomHex(8) + "-01"
}

func ensureRequestID(r *http.Request) string {
	if id := strings.TrimSpace(r.Header.Get("X-Request-Id")); validRequestID(id) {
		return id
	}
	return randomHex(8)
}

// headerContainsToken 判断逗号分隔的头（如 Connection: keep-alive, Upgrade）是否含某个 token。
func headerContainsToken(h http.Header, name, token string) bool {
	for _, value := range h.Values(name) {
		for _, part := range strings.Split(value, ",") {
			if strings.EqualFold(strings.TrimSpace(part), token) {
				return true
			}
		}
	}
	return false
}

func validRequestID(id string) bool {
	if id == "" || len(id) > 128 {
		return false
	}
	for _, c := range id {
		if c < 0x21 || c > 0x7e {
			return false
		}
	}
	return true
}

func randomHex(n int) string {
	b := make([]byte, n)
	if _, err := rand.Read(b); err != nil {
		return fmt.Sprintf("%0*x", n*2, time.Now().UnixNano())
	}
	return hex.EncodeToString(b)
}

func upstreamOverridesFromEnv() (map[string]*url.URL, error) {
	out := make(map[string]*url.URL)
	for _, kv := range os.Environ() {
		key, value, ok := strings.Cut(kv, "=")
		if !ok || value == "" || !strings.HasPrefix(key, "UPSTREAM_") {
			continue
		}
		service := strings.ToLower(strings.ReplaceAll(strings.TrimPrefix(key, "UPSTREAM_"), "_", "-"))
		u, err := parseFixedURL(value)
		if err != nil {
			return nil, fmt.Errorf("%s: %w", key, err)
		}
		out[service] = u
	}
	if len(out) == 0 {
		return nil, nil
	}
	return out, nil
}
