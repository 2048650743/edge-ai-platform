package main

import (
	"encoding/json"
	"fmt"
	"io"
	"math/rand"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"
)

// ---------------------------------------------------------------------------
// HTTP 入口：健康检查 + CORS + 可信头 + 路由转发
// ---------------------------------------------------------------------------

func buildHandler(cfg *Config, resolver *Resolver) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/actuator/health", healthHandler)

	var handler http.Handler = http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		routeRequest(cfg, resolver, w, r)
	})
	handler = trustedHeaders(cfg, handler)
	handler = cors(cfg, handler)
	mux.Handle("/", handler)
	return mux
}

func healthHandler(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		w.WriteHeader(http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	_, _ = w.Write([]byte(`{"status":"UP"}`))
}

// routeRequest 找到第一条匹配的路由，把请求转发过去。
func routeRequest(cfg *Config, resolver *Resolver, w http.ResponseWriter, r *http.Request) {
	for _, route := range cfg.Routes {
		if !route.matches(r.URL.Path) {
			continue
		}
		target, err := resolver.pick(route.Service)
		if err != nil {
			http.Error(w, `{"error":"no upstream"}`, http.StatusBadGateway)
			return
		}

		proxy := httputil.NewSingleHostReverseProxy(target)
		proxy.FlushInterval = -1 // SSE / WebSocket 立即下发，不缓冲
		proxy.Director = func(req *http.Request) {
			req.URL.Scheme = target.Scheme
			req.URL.Host = target.Host
			req.URL.Path = route.rewrite(req.URL.Path)
			req.URL.RawPath = ""
			// 不改 req.Host：等价于 Spring 的 PreserveHostHeader。
		}
		proxy.ServeHTTP(w, r)
		return
	}
	http.NotFound(w, r)
}

func (r Route) matches(path string) bool {
	for _, pattern := range r.Paths {
		if matchPattern(pattern, path) {
			return true
		}
	}
	return false
}

// matchPattern 支持三种写法：/x/**（前缀）、/x/*（单个路径段）、/x（精确）。
func matchPattern(pattern, path string) bool {
	if strings.HasSuffix(pattern, "/**") {
		prefix := strings.TrimSuffix(pattern, "/**")
		return path == prefix || strings.HasPrefix(path, prefix+"/")
	}
	if !strings.Contains(pattern, "*") {
		return path == pattern
	}
	ps := strings.Split(strings.Trim(pattern, "/"), "/")
	xs := strings.Split(strings.Trim(path, "/"), "/")
	if len(ps) != len(xs) {
		return false
	}
	for i := range ps {
		if ps[i] != "*" && ps[i] != xs[i] {
			return false
		}
	}
	return true
}

// rewrite 等价于 Spring 的 RewritePath：去掉前缀再加前缀。
func (r Route) rewrite(path string) string {
	if r.StripPrefix == "" && r.AddPrefix == "" {
		return path
	}
	p := path
	if r.StripPrefix != "" {
		p = strings.TrimPrefix(p, r.StripPrefix)
	}
	if p == "" {
		p = "/"
	}
	return r.AddPrefix + p
}

// ---------------------------------------------------------------------------
// CORS：只回显白名单里的来源，预检不匹配就拒绝
// ---------------------------------------------------------------------------

func cors(cfg *Config, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		origin := r.Header.Get("Origin")
		allowed := origin != "" && originAllowed(cfg.CORS, origin)
		if allowed {
			w.Header().Set("Access-Control-Allow-Origin", origin)
			w.Header().Set("Access-Control-Allow-Methods", "GET, POST, PUT, PATCH, DELETE, OPTIONS")
			w.Header().Set("Access-Control-Allow-Credentials", "true")
			w.Header().Set("Access-Control-Max-Age", strconv.Itoa(cfg.CORSMaxAge))
			// 预检请求带了哪些头就允许哪些头（等价于 Spring 的 allowedHeaders: "*"）。
			if h := r.Header.Get("Access-Control-Request-Headers"); h != "" {
				w.Header().Set("Access-Control-Allow-Headers", h)
			} else {
				w.Header().Set("Access-Control-Allow-Headers", "Authorization, Content-Type, Accept, Origin, X-Requested-With, X-Tenant-Id")
			}
		}
		if r.Method == http.MethodOptions {
			if allowed {
				w.WriteHeader(http.StatusOK)
			} else {
				w.WriteHeader(http.StatusForbidden)
			}
			return
		}
		next.ServeHTTP(w, r)
	})
}

func originAllowed(patterns []string, origin string) bool {
	for _, p := range patterns {
		if p == "*" || p == origin {
			return true
		}
		if parts := strings.SplitN(p, "*", 2); len(parts) == 2 &&
			strings.HasPrefix(origin, parts[0]) && strings.HasSuffix(origin, parts[1]) {
			return true
		}
	}
	return false
}

// ---------------------------------------------------------------------------
// 可信头：外部传入的令牌/租户头一律剥掉，只给 agent 路由注入网关持有的令牌
// ---------------------------------------------------------------------------

func trustedHeaders(cfg *Config, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		r.Header.Del(cfg.InternalTokenHeader)
		r.Header.Del(cfg.TenantHeader)

		if strings.HasPrefix(r.URL.Path, "/api/agent/") || strings.HasPrefix(r.URL.Path, "/ws/agent/") {
			if token := strings.TrimSpace(os.Getenv(cfg.InternalTokenEnv)); token != "" {
				r.Header.Set(cfg.InternalTokenHeader, token)
			}
		}
		next.ServeHTTP(w, r)
	})
}

// ---------------------------------------------------------------------------
// 服务发现：UPSTREAM_* > Nacos > 静态地址
// ---------------------------------------------------------------------------

type Resolver struct {
	nacosURL  string
	namespace string
	enabled   bool
	refresh   time.Duration
	client    *http.Client
	overrides map[string]string
	statics   map[string]string

	mu    sync.RWMutex
	cache map[string]cacheEntry
}

type cacheEntry struct {
	addrs []string
	at    time.Time
}

func newResolver(cfg *Config) (*Resolver, error) {
	r := &Resolver{
		namespace: cfg.NacosNamespace,
		enabled:   cfg.NacosEnabled,
		refresh:   time.Duration(cfg.RefreshSec) * time.Second,
		client:    &http.Client{Timeout: 3 * time.Second},
		overrides: cfg.Upstreams,
		statics:   cfg.Statics,
		cache:     map[string]cacheEntry{},
	}
	if r.refresh <= 0 {
		r.refresh = 5 * time.Second
	}

	if r.enabled {
		base := strings.TrimSpace(cfg.NacosAddr)
		if base == "" {
			return nil, fmt.Errorf("nacos address is empty")
		}
		if !strings.Contains(base, "://") {
			base = "http://" + base
		}
		u, err := url.Parse(base)
		if err != nil || u.Host == "" {
			return nil, fmt.Errorf("invalid nacos address %q", cfg.NacosAddr)
		}
		r.nacosURL = strings.TrimSuffix(u.String(), "/")
	}
	return r, nil
}

func (r *Resolver) describe() string {
	if r.enabled && r.nacosURL != "" {
		return "nacos"
	}
	return "static"
}

// pick 返回一个可直接使用的上游地址。多个实例时随机挑一个（简单负载均衡）。
func (r *Resolver) pick(service string) (*url.URL, error) {
	if raw, ok := r.overrides[service]; ok {
		return normalizeURL(raw)
	}
	addrs, err := r.addrs(service)
	if err != nil {
		return nil, err
	}
	if len(addrs) == 0 {
		return nil, fmt.Errorf("no instances for service %q", service)
	}
	return &url.URL{Scheme: "http", Host: addrs[rand.Intn(len(addrs))]}, nil
}

func (r *Resolver) addrs(service string) ([]string, error) {
	r.mu.RLock()
	entry, ok := r.cache[service]
	r.mu.RUnlock()
	if ok && time.Since(entry.at) < r.refresh {
		return entry.addrs, nil
	}

	addrs, err := r.fetch(service)
	if err != nil {
		if ok {
			return entry.addrs, nil // Nacos 抖动时先用旧结果
		}
		return nil, err
	}

	r.mu.Lock()
	r.cache[service] = cacheEntry{addrs: addrs, at: time.Now()}
	r.mu.Unlock()
	return addrs, nil
}

func (r *Resolver) fetch(service string) ([]string, error) {
	if !r.enabled {
		if addrs, ok := r.staticAddrs(service); ok {
			return addrs, nil
		}
		return nil, fmt.Errorf("no static upstream for service %q", service)
	}

	addrs, err := r.fetchNacos(service)
	if err == nil && len(addrs) > 0 {
		return addrs, nil
	}
	// Nacos 报错或没有健康实例时，退回静态地址。
	if static, ok := r.staticAddrs(service); ok {
		return static, nil
	}
	if err != nil {
		return nil, err
	}
	return nil, fmt.Errorf("no healthy instances for service %q", service)
}

func (r *Resolver) staticAddrs(service string) ([]string, bool) {
	raw, ok := r.statics[service]
	if !ok {
		return nil, false
	}
	u, err := normalizeURL(raw)
	if err != nil {
		return nil, false
	}
	return []string{u.Host}, true
}

func (r *Resolver) fetchNacos(service string) ([]string, error) {
	q := url.Values{}
	q.Set("serviceName", service)
	q.Set("healthyOnly", "true")
	if r.namespace != "" {
		q.Set("namespaceId", r.namespace)
	}

	resp, err := r.client.Get(r.nacosURL + "/nacos/v1/ns/instance/list?" + q.Encode())
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("nacos returned %s", resp.Status)
	}

	var list struct {
		Hosts []struct {
			IP      string `json:"ip"`
			Port    int    `json:"port"`
			Healthy bool   `json:"healthy"`
			Enabled bool   `json:"enabled"`
		} `json:"hosts"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(&list); err != nil {
		return nil, err
	}

	addrs := make([]string, 0, len(list.Hosts))
	for _, h := range list.Hosts {
		if h.Healthy && h.Enabled && h.IP != "" && h.Port > 0 {
			addrs = append(addrs, net.JoinHostPort(h.IP, strconv.Itoa(h.Port)))
		}
	}
	return addrs, nil
}

// normalizeURL 允许写 127.0.0.1:8080 这种不带 scheme 的地址。
func normalizeURL(raw string) (*url.URL, error) {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return nil, fmt.Errorf("empty url")
	}
	if !strings.Contains(raw, "://") {
		raw = "http://" + raw
	}
	u, err := url.Parse(raw)
	if err != nil {
		return nil, err
	}
	if u.Host == "" {
		return nil, fmt.Errorf("missing host in %q", raw)
	}
	return u, nil
}
