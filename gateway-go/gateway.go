package main

import (
	"encoding/json"
	"fmt"
	"log/slog"
	"net/http"
	"strings"
	"time"

	config "github.com/go-kratos/gateway/api/gateway/config/v1"
	corsv1 "github.com/go-kratos/gateway/api/gateway/middleware/cors/v1"
	"google.golang.org/protobuf/types/known/anypb"
	"google.golang.org/protobuf/types/known/durationpb"
)

const (
	proxyTimeout       = 10 * time.Minute
	streamProxyTimeout = 30 * time.Minute
)

// buildGatewayConfig 把我们自己的配置翻译成 go-kratos/gateway 的配置。
// 路由匹配、负载均衡、服务发现、重试、流式代理全部交给库处理。
func buildGatewayConfig(cfg *Config) (*config.Gateway, error) {
	gw := &config.Gateway{
		Name:    "api-gateway",
		Version: version,
	}

	middlewares := []*config.Middleware{
		{Name: "trusted_headers"},
		{Name: "request_id"},
		{Name: "agent_rewrite"},
		{Name: "logging"},
	}
	corsMiddleware, err := buildCORSMiddleware(cfg.CORS)
	if err != nil {
		return nil, err
	}
	if corsMiddleware != nil {
		middlewares = append(middlewares, corsMiddleware)
	}
	gw.Middlewares = middlewares

	for _, route := range cfg.Routes {
		for _, pattern := range route.Paths {
			endpoint, err := buildEndpoint(cfg, route, pattern)
			if err != nil {
				return nil, fmt.Errorf("route %q path %q: %w", route.ID, pattern, err)
			}
			gw.Endpoints = append(gw.Endpoints, endpoint)
		}
	}
	if len(gw.Endpoints) == 0 {
		return nil, fmt.Errorf("gateway has no endpoints")
	}
	return gw, nil
}

func buildEndpoint(cfg *Config, route RouteConfig, pattern string) (*config.Endpoint, error) {
	target, err := upstreamTarget(cfg, route.Upstream)
	if err != nil {
		return nil, err
	}

	timeout := proxyTimeout
	stream := route.Stream || route.WebSocket
	if stream {
		timeout = streamProxyTimeout
	}

	return &config.Endpoint{
		Path:     translatePath(pattern),
		Protocol: config.Protocol_HTTP,
		Timeout:  durationpb.New(timeout),
		Backends: []*config.Backend{{Target: target}},
		Stream:   stream,
	}, nil
}

// upstreamTarget 把 nacos://service / http://host:port 转成网关库的 target。
// 直连目标使用 host:port；服务发现目标使用 discovery:///service。
func upstreamTarget(cfg *Config, raw string) (string, error) {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return "", fmt.Errorf("empty upstream")
	}
	if service, ok := strings.CutPrefix(raw, "nacos://"); ok {
		service = strings.TrimSpace(service)
		if service == "" {
			return "", fmt.Errorf("empty nacos service name")
		}
		if cfg.Discovery.Enabled {
			return "discovery:///" + service, nil
		}
		static, ok := cfg.Upstreams[service]
		if !ok || strings.TrimSpace(static) == "" {
			return "", fmt.Errorf("no static upstream for service %q", service)
		}
		raw = static
	}

	u, err := parseTargetURL(raw)
	if err != nil {
		return "", err
	}
	return u.Host, nil
}

func buildCORSMiddleware(cfg CORSConfig) (*config.Middleware, error) {
	hosts := make([]string, 0, len(cfg.AllowedOriginPatterns))
	seen := make(map[string]bool, len(cfg.AllowedOriginPatterns))
	for _, origin := range cfg.AllowedOriginPatterns {
		host := corsHostPattern(origin)
		if host == "" || seen[host] {
			continue
		}
		seen[host] = true
		hosts = append(hosts, host)
	}
	if len(hosts) == 0 {
		return nil, nil
	}

	options := &corsv1.Cors{
		AllowCredentials: cfg.AllowCredentials,
		AllowOrigins:     hosts,
		AllowMethods:     []string{"GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"},
		AllowHeaders: []string{
			"Authorization", "Content-Type", "Accept", "Origin",
			"X-Requested-With", "X-Request-Id", "Traceparent", "X-Tenant-Id",
		},
		MaxAge: durationpb.New(time.Duration(cfg.MaxAgeSec) * time.Second),
	}
	packed, err := anypb.New(options)
	if err != nil {
		return nil, fmt.Errorf("build cors options: %w", err)
	}
	return &config.Middleware{Name: "cors", Options: packed}, nil
}

// outerGateway 在网关库外面加两件事：
//   - /actuator/* 本地端点（Docker healthcheck 和运维接口）
//   - 其余请求原样交给网关库
type outerGateway struct {
	proxy     http.Handler
	cfg       *Config
	discovery *serviceDiscovery
	startedAt time.Time
	log       *slog.Logger
}

func newOuterGateway(proxy http.Handler, cfg *Config, discovery *serviceDiscovery, logger *slog.Logger) http.Handler {
	g := &outerGateway{
		proxy:     proxy,
		cfg:       cfg,
		discovery: discovery,
		startedAt: time.Now(),
		log:       logger,
	}

	mux := http.NewServeMux()
	mux.HandleFunc("/actuator/health", g.health)
	mux.HandleFunc("/actuator/health/liveness", g.health)
	mux.HandleFunc("/actuator/health/readiness", g.health)
	mux.HandleFunc("/actuator/info", g.info)
	mux.HandleFunc("/actuator/gateway/routes", g.routes)
	mux.Handle("/", proxy)
	return mux
}

func (g *outerGateway) health(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"status":         "UP",
		"service":        "api-gateway",
		"implementation": "go-kratos-gateway",
		"discovery":      g.discovery.Describe(),
		"uptimeSec":      int(time.Since(g.startedAt).Seconds()),
	})
}

func (g *outerGateway) info(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, map[string]string{
		"app":            "api-gateway",
		"implementation": "go-kratos-gateway",
		"version":        version,
		"go":             runtimeVersion(),
	})
}

type routeView struct {
	ID          string   `json:"id"`
	Paths       []string `json:"paths"`
	Upstream    string   `json:"upstream"`
	StripPrefix string   `json:"stripPrefix,omitempty"`
	AddPrefix   string   `json:"addPrefix,omitempty"`
	WebSocket   bool     `json:"websocket,omitempty"`
	Stream      bool     `json:"stream,omitempty"`
}

func (g *outerGateway) routes(w http.ResponseWriter, _ *http.Request) {
	views := make([]routeView, 0, len(g.cfg.Routes))
	for _, route := range g.cfg.Routes {
		views = append(views, routeView{
			ID:          route.ID,
			Paths:       route.Paths,
			Upstream:    route.Upstream,
			StripPrefix: route.StripPrefix,
			AddPrefix:   route.AddPrefix,
			WebSocket:   route.WebSocket,
			Stream:      route.Stream,
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"count":     len(views),
		"discovery": g.discovery.Describe(),
		"routes":    views,
	})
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
