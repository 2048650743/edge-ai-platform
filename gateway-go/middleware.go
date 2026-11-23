package main

import (
	"crypto/rand"
	"encoding/hex"
	"fmt"
	"net/http"
	"os"
	"regexp"
	"strings"
	"time"

	config "github.com/go-kratos/gateway/api/gateway/config/v1"
	"github.com/go-kratos/gateway/middleware"
)

// trustedSettings 由 main 在构建网关配置前注入，避免把敏感令牌写进配置文件。
var trustedSettings = TrustedConfig{
	InternalTokenHeader: "X-Internal-Token",
	TenantHeader:        "X-Tenant-Id",
	InternalTokenEnv:    "INTERNAL_TOKEN",
}

func configureTrusted(c TrustedConfig) {
	trustedSettings = c
}

func init() {
	middleware.Register("trusted_headers", trustedHeaders)
	middleware.Register("request_id", requestID)
	middleware.Register("agent_rewrite", agentRewrite)
}

// trustedHeaders 是网关库的 RoundTripper 中间件：
// 外部传入的可信头一律剥离，agent 路由注入网关持有的内部令牌。
func trustedHeaders(*config.Middleware) (middleware.Middleware, error) {
	return func(next http.RoundTripper) http.RoundTripper {
		return middleware.RoundTripperFunc(func(req *http.Request) (*http.Response, error) {
			req.Header.Del(trustedSettings.InternalTokenHeader)
			req.Header.Del(trustedSettings.TenantHeader)

			token := ""
			if trustedSettings.InternalTokenEnv != "" {
				token = strings.TrimSpace(os.Getenv(trustedSettings.InternalTokenEnv))
			}
			if token != "" && pathNeedsInternalToken(req.URL.Path, trustedSettings.InternalTokenRoutes) {
				req.Header.Set(trustedSettings.InternalTokenHeader, token)
			}
			return next.RoundTrip(req)
		})
	}, nil
}

// requestID 保证每跳都有 X-Request-Id，并生成/透传合法的 W3C traceparent。
// 网关不导出自己的 span，但下游 OTel Agent 会把它当成父上下文。
func requestID(*config.Middleware) (middleware.Middleware, error) {
	return func(next http.RoundTripper) http.RoundTripper {
		return middleware.RoundTripperFunc(func(req *http.Request) (*http.Response, error) {
			id := ensureRequestID(req)
			req.Header.Set("X-Request-Id", id)
			req.Header.Set("Traceparent", ensureTraceparent(req.Header.Get("Traceparent")))

			resp, err := next.RoundTrip(req)
			if resp != nil {
				resp.Header.Del("X-Request-Id")
				resp.Header.Set("X-Request-Id", id)
			}
			return resp, err
		})
	}, nil
}

// agentRewrite 在路由匹配之后、真正发往上游之前改写路径，
// 因此不会影响 /api/agent/** 的路由匹配。
func agentRewrite(*config.Middleware) (middleware.Middleware, error) {
	return func(next http.RoundTripper) http.RoundTripper {
		return middleware.RoundTripperFunc(func(req *http.Request) (*http.Response, error) {
			req.URL.Path = agentRewritePath(req.URL.Path)
			return next.RoundTrip(req)
		})
	}, nil
}

var traceparentRe = regexp.MustCompile(`^([0-9a-f]{2})-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$`)

// ensureTraceparent 保留合法的 W3C traceparent，否则生成一个新的。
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
