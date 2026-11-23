package main

import (
	"fmt"
	"net/url"
	"strings"
	"sync/atomic"
)

type compiledRoute struct {
	cfg      RouteConfig
	patterns []string
	upstream upstreamRef
	rr       atomic.Uint64
}

type upstreamRef struct {
	// service 非空表示走服务发现（Nacos 或静态服务名表）
	service string
	// fixed 非空表示直连固定地址，不再做服务发现
	fixed *url.URL
}

func compileRoutes(routes []RouteConfig) ([]*compiledRoute, error) {
	out := make([]*compiledRoute, 0, len(routes))
	for _, rc := range routes {
		up, err := parseUpstream(rc.Upstream)
		if err != nil {
			return nil, fmt.Errorf("route %q: %w", rc.ID, err)
		}
		out = append(out, &compiledRoute{
			cfg:      rc,
			patterns: append([]string(nil), rc.Paths...),
			upstream: up,
		})
	}
	return out, nil
}

func parseUpstream(raw string) (upstreamRef, error) {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return upstreamRef{}, fmt.Errorf("empty upstream")
	}
	if name, ok := strings.CutPrefix(raw, "nacos://"); ok {
		name = strings.TrimSpace(name)
		if name == "" {
			return upstreamRef{}, fmt.Errorf("empty nacos service name")
		}
		return upstreamRef{service: name}, nil
	}
	u, err := parseFixedURL(raw)
	if err != nil {
		return upstreamRef{}, err
	}
	return upstreamRef{fixed: u}, nil
}

func parseFixedURL(raw string) (*url.URL, error) {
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
	switch u.Scheme {
	case "ws":
		u.Scheme = "http"
	case "wss":
		u.Scheme = "https"
	}
	if u.Host == "" {
		return nil, fmt.Errorf("missing host in %q", raw)
	}
	u.Path = strings.TrimSuffix(u.Path, "/")
	return u, nil
}

// matchPath 实现 Spring PathPattern 的常用子集：
//   - 字面量按段精确匹配
//   - * 匹配一个非空路径段
//   - ** 匹配剩余任意段（含零段）
//
// 与 Spring 一样大小写敏感、忽略查询串。末尾斜杠会被忽略。
func matchPath(pattern, path string) bool {
	return matchSegments(splitPath(pattern), splitPath(path))
}

func matchSegments(pattern, segments []string) bool {
	for i, p := range pattern {
		if p == "**" {
			return true
		}
		if i >= len(segments) {
			return false
		}
		if p == "*" {
			continue
		}
		if p != segments[i] {
			return false
		}
	}
	return len(pattern) == len(segments)
}

func splitPath(p string) []string {
	p = strings.Trim(p, "/")
	if p == "" {
		return nil
	}
	return strings.Split(p, "/")
}

// rewriteRequestPath 等价于 Spring 的 RewritePath=/api/agent/(?<segment>.*), /v1/${segment}
func rewriteRequestPath(cfg RouteConfig, path string) string {
	if cfg.StripPrefix != "" {
		if strings.HasPrefix(path, cfg.StripPrefix) {
			path = path[len(cfg.StripPrefix):]
		} else if path == strings.TrimSuffix(cfg.StripPrefix, "/") {
			path = "/"
		}
	}
	if path == "" {
		path = "/"
	}
	if cfg.AddPrefix != "" {
		path = strings.TrimSuffix(cfg.AddPrefix, "/") + path
	}
	return path
}

// joinUpstreamPath 拼接上游 base path 与重写后的请求路径。
func joinUpstreamPath(base, path string) (string, string) {
	switch {
	case base == "" || base == "/":
		if path == "" {
			path = "/"
		}
		return path, ""
	case strings.HasSuffix(base, "/") && strings.HasPrefix(path, "/"):
		return base + path[1:], ""
	case !strings.HasSuffix(base, "/") && !strings.HasPrefix(path, "/"):
		return base + "/" + path, ""
	default:
		return base + path, ""
	}
}

// matchOriginPattern 支持 Spring allowedOriginPatterns 的通配写法（如 http://*.example.com），
// 并做大小写不敏感比较。
func matchOriginPattern(pattern, origin string) bool {
	pattern = strings.TrimSpace(pattern)
	if pattern == "" {
		return false
	}
	if pattern == "*" {
		return true
	}
	return globMatch(strings.ToLower(pattern), strings.ToLower(origin))
}

func globMatch(pattern, s string) bool {
	parts := strings.Split(pattern, "*")
	if len(parts) == 1 {
		return pattern == s
	}
	if !strings.HasPrefix(s, parts[0]) {
		return false
	}
	s = s[len(parts[0]):]
	for i := 1; i < len(parts)-1; i++ {
		idx := strings.Index(s, parts[i])
		if idx < 0 {
			return false
		}
		s = s[idx+len(parts[i]):]
	}
	return strings.HasSuffix(s, parts[len(parts)-1])
}
