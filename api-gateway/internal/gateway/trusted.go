package gateway

import (
	"net/http"
	"os"
	"strings"

	"github.com/fhg/edge-ai-platform/api-gateway/internal/config"
)

// trustedHeaders 剥掉外部传入的令牌/租户头，只给 agent 路由注入网关持有的令牌。
func trustedHeaders(cfg *config.Config, next http.Handler) http.Handler {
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
