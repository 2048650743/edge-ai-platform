package gateway

import (
	"strings"

	"github.com/fhg/edge-ai-platform/api-gateway/internal/config"
)

// matchRoute 按声明顺序返回第一条命中的路由。
func matchRoute(routes []config.Route, path string) (config.Route, bool) {
	for _, route := range routes {
		if routeMatches(route, path) {
			return route, true
		}
	}
	return config.Route{}, false
}

func routeMatches(route config.Route, path string) bool {
	for _, pattern := range route.Paths {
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

// rewritePath 等价于 Spring 的 RewritePath：去掉前缀再加前缀。
func rewritePath(route config.Route, path string) string {
	if route.StripPrefix == "" && route.AddPrefix == "" {
		return path
	}
	p := path
	if route.StripPrefix != "" {
		p = strings.TrimPrefix(p, route.StripPrefix)
	}
	if p == "" {
		p = "/"
	}
	return route.AddPrefix + p
}
