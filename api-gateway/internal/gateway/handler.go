// Package gateway 负责 HTTP 入口：健康检查、CORS、可信头治理和反向代理。
package gateway

import (
	"net/http"
	"net/http/httputil"
	"net/url"

	"github.com/fhg/edge-ai-platform/api-gateway/internal/config"
)

// UpstreamResolver 为某个服务挑一个上游地址，由 discovery.Resolver 实现。
type UpstreamResolver interface {
	Pick(service string) (*url.URL, error)
}

// NewHandler 组装完整的 HTTP 处理器：健康检查 + CORS + 可信头 + 路由转发。
func NewHandler(cfg *config.Config, resolver UpstreamResolver) http.Handler {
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
func routeRequest(cfg *config.Config, resolver UpstreamResolver, w http.ResponseWriter, r *http.Request) {
	route, ok := matchRoute(cfg.Routes, r.URL.Path)
	if !ok {
		http.NotFound(w, r)
		return
	}

	target, err := resolver.Pick(route.Service)
	if err != nil {
		http.Error(w, `{"error":"no upstream"}`, http.StatusBadGateway)
		return
	}

	proxy := httputil.NewSingleHostReverseProxy(target)
	proxy.FlushInterval = -1 // SSE / WebSocket 立即下发，不缓冲
	proxy.Director = func(req *http.Request) {
		req.URL.Scheme = target.Scheme
		req.URL.Host = target.Host
		req.URL.Path = rewritePath(route, req.URL.Path)
		req.URL.RawPath = ""
		// 不改 req.Host：等价于 Spring 的 PreserveHostHeader。
	}
	proxy.ServeHTTP(w, r)
}
