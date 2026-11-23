package main

import (
	"fmt"
	"net"
	"net/url"
	"strings"
)

// translatePath 把 Spring PathPattern 的常用子集转成 gorilla/mux（网关库使用）的模式：
//   - **   → {path:.*}，匹配剩余任意层
//   - *    → {pN}，匹配一个路径段
//   - 字面量保持不变
//
// 例如 /api/cases/*/report → /api/cases/{p0}/report。
func translatePath(pattern string) string {
	pattern = strings.TrimSpace(pattern)
	if pattern == "" || pattern == "/" {
		return "/"
	}
	segments := strings.Split(strings.Trim(pattern, "/"), "/")
	out := make([]string, 0, len(segments))
	star := 0
	for _, seg := range segments {
		switch seg {
		case "**":
			out = append(out, "{path:.*}")
		case "*":
			out = append(out, fmt.Sprintf("{p%d}", star))
			star++
		default:
			out = append(out, seg)
		}
	}
	return "/" + strings.Join(out, "/")
}

// agentRewritePath 等价于 Spring 的
// RewritePath=/api/agent/(?<segment>.*), /v1/${segment}
func agentRewritePath(path string) string {
	if path == "/api/agent" {
		return "/v1"
	}
	if rest, ok := strings.CutPrefix(path, "/api/agent/"); ok {
		return "/v1/" + rest
	}
	return path
}

// corsHostPattern 把完整 origin 转成网关库 CORS 配置使用的主机名。
// 库内按 Hostname 比较，所以 http://localhost:5173 和 http://localhost:3000
// 会合并成同一个 localhost。
func corsHostPattern(origin string) string {
	origin = strings.TrimSpace(origin)
	if origin == "" {
		return ""
	}
	if origin == "*" {
		return "*"
	}
	if strings.Contains(origin, "://") {
		if u, err := url.Parse(origin); err == nil && u.Hostname() != "" {
			return strings.ToLower(u.Hostname())
		}
	}
	host := origin
	if h, _, err := net.SplitHostPort(origin); err == nil {
		host = h
	}
	return strings.ToLower(host)
}

// pathNeedsInternalToken 判断当前请求是否需要注入网关持有的内部令牌。
func pathNeedsInternalToken(path string, prefixes []string) bool {
	for _, prefix := range prefixes {
		if strings.HasPrefix(path, prefix) {
			return true
		}
	}
	return false
}
