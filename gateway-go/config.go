package main

import (
	"encoding/json"
	"fmt"
	"net/url"
	"os"
	"strconv"
	"strings"
)

// Config 对应 Spring Cloud Gateway 的 application.yml：
// 服务端口、CORS 白名单、路由表、上游地址、可信头治理。
// 默认值内置在代码里，可用 GATEWAY_CONFIG 指向 JSON 文件做局部覆盖，
// 再用环境变量做局部覆盖（与 docker-compose 的环境变量同名）。
type Config struct {
	Server    ServerConfig      `json:"server"`
	CORS      CORSConfig        `json:"cors"`
	Discovery DiscoveryConfig   `json:"discovery"`
	Trusted   TrustedConfig     `json:"trustedHeaders"`
	Routes    []RouteConfig     `json:"routes"`
	Upstreams map[string]string `json:"staticUpstreams"`
}

type ServerConfig struct {
	Addr                 string `json:"addr"`
	Port                 int    `json:"port"`
	ReadHeaderTimeoutSec int    `json:"readHeaderTimeoutSec"`
	IdleTimeoutSec       int    `json:"idleTimeoutSec"`
	ShutdownTimeoutSec   int    `json:"shutdownTimeoutSec"`
}

type CORSConfig struct {
	AllowedOriginPatterns []string `json:"allowedOriginPatterns"`
	AllowCredentials      bool     `json:"allowCredentials"`
	MaxAgeSec             int      `json:"maxAgeSec"`
}

type DiscoveryConfig struct {
	NacosAddr  string `json:"nacosAddr"`
	Namespace  string `json:"namespace"`
	Enabled    bool   `json:"enabled"`
	RefreshSec int    `json:"refreshSec"`
}

type TrustedConfig struct {
	InternalTokenHeader string   `json:"internalTokenHeader"`
	TenantHeader        string   `json:"tenantHeader"`
	InternalTokenEnv    string   `json:"internalTokenEnv"`
	InternalTokenRoutes []string `json:"internalTokenRoutes"`
}

type RouteConfig struct {
	ID          string   `json:"id"`
	Paths       []string `json:"paths"`
	Upstream    string   `json:"upstream"`
	StripPrefix string   `json:"stripPrefix,omitempty"`
	AddPrefix   string   `json:"addPrefix,omitempty"`
	WebSocket   bool     `json:"websocket,omitempty"`
	// Stream 交给网关库的 stream 模式处理：SSE、WebSocket 等长连接不缓冲。
	Stream bool `json:"stream,omitempty"`
}

func defaultConfig() *Config {
	return &Config{
		Server: ServerConfig{
			Addr:                 "",
			Port:                 8080,
			ReadHeaderTimeoutSec: 10,
			IdleTimeoutSec:       120,
			ShutdownTimeoutSec:   15,
		},
		CORS: CORSConfig{
			AllowedOriginPatterns: []string{
				"http://localhost:5173",
				"http://localhost:3000",
				"http://localhost:8081",
			},
			AllowCredentials: true,
			MaxAgeSec:        1800,
		},
		Discovery: DiscoveryConfig{
			NacosAddr:  "nacos:8848",
			Namespace:  "",
			Enabled:    true,
			RefreshSec: 5,
		},
		Trusted: TrustedConfig{
			InternalTokenHeader: "X-Internal-Token",
			TenantHeader:        "X-Tenant-Id",
			InternalTokenEnv:    "INTERNAL_TOKEN",
			InternalTokenRoutes: []string{"/api/agent/", "/ws/agent/"},
		},
		Routes:    defaultRoutes(),
		Upstreams: defaultUpstreams(),
	}
}

// defaultRoutes 与 api-gateway/src/main/resources/application.yml 的路由表一一对应，
// 顺序也必须一致：Spring Cloud Gateway 按声明顺序取第一个匹配的路由。
func defaultRoutes() []RouteConfig {
	return []RouteConfig{
		{ID: "auth-service-route", Paths: []string{"/api/auth/**"}, Upstream: "nacos://auth-service"},
		{ID: "review-service-route", Paths: []string{"/api/reviews/**"}, Upstream: "nacos://review-service"},
		{ID: "analytics-service-route-alerts", Paths: []string{"/api/cases/alerts", "/api/cases/alerts/**"}, Upstream: "nacos://case-service"},
		{ID: "analytics-service-route", Paths: []string{"/api/cases/trends/**", "/api/cases/clusters", "/api/cases/models/**"}, Upstream: "nacos://analytics-service"},
		{ID: "case-service-report-route", Paths: []string{"/api/cases/*/report"}, Upstream: "nacos://case-service"},
		{ID: "case-service-detail-route", Paths: []string{"/api/cases/*/signal", "/api/cases/*/explain"}, Upstream: "nacos://case-service"},
		{ID: "case-service-wild-route", Paths: []string{"/api/cases/*"}, Upstream: "nacos://case-service"},
		{ID: "case-service-route", Paths: []string{"/api/cases/**"}, Upstream: "nacos://case-service"},
		{ID: "patient-service-route", Paths: []string{"/api/patients/**"}, Upstream: "nacos://case-service"},
		{ID: "device-service-route", Paths: []string{"/api/devices/**"}, Upstream: "nacos://case-service"},
		{ID: "collection-service-route", Paths: []string{"/api/collections/**"}, Upstream: "nacos://case-service"},
		{ID: "advice-service-route", Paths: []string{"/api/advice/**"}, Upstream: "nacos://case-service"},
		{ID: "feedback-service-route", Paths: []string{"/api/feedback/**"}, Upstream: "nacos://case-service"},
		{ID: "followup-service-route", Paths: []string{"/api/followups/**"}, Upstream: "nacos://case-service"},
		{ID: "diagnosis-service-route", Paths: []string{"/api/diagnosis/**"}, Upstream: "nacos://case-service"},
		{ID: "worklist-service-route", Paths: []string{"/api/worklist/**"}, Upstream: "nacos://case-service"},
		{ID: "case-service-health", Paths: []string{"/health"}, Upstream: "nacos://case-service"},
		{
			ID:          "agent-service-stream-route",
			Paths:       []string{"/api/agent/diagnosis/stream"},
			Upstream:    "nacos://agent-service",
			StripPrefix: "/api/agent",
			AddPrefix:   "/v1",
			Stream:      true,
		},
		{
			ID:          "agent-service-route",
			Paths:       []string{"/api/agent/**"},
			Upstream:    "nacos://agent-service",
			StripPrefix: "/api/agent",
			AddPrefix:   "/v1",
		},
		{
			ID:        "agent-service-ws-route",
			Paths:     []string{"/ws/agent/**"},
			Upstream:  "nacos://agent-service",
			WebSocket: true,
			Stream:    true,
		},
	}
}

// defaultUpstreams 是 Nacos 不可达时的兜底地址，同时也用于本地静态模式。
// 容器内用 compose 服务名，本地开发用 UPSTREAM_* 环境变量覆盖。
func defaultUpstreams() map[string]string {
	return map[string]string{
		"auth-service":      "http://auth-service:8082",
		"case-service":      "http://case-service:8081",
		"review-service":    "http://review-service:8083",
		"analytics-service": "http://analytics-service:8084",
		"report-service":    "http://report-service:8085",
		"agent-service":     "http://agent-service:8001",
	}
}

func loadConfig() (*Config, error) {
	cfg := defaultConfig()

	if path := strings.TrimSpace(os.Getenv("GATEWAY_CONFIG")); path != "" {
		data, err := os.ReadFile(path)
		if err != nil {
			return nil, fmt.Errorf("read GATEWAY_CONFIG %s: %w", path, err)
		}
		if err := json.Unmarshal(data, cfg); err != nil {
			return nil, fmt.Errorf("parse GATEWAY_CONFIG %s: %w", path, err)
		}
	}

	applyEnv(cfg)

	if err := cfg.validate(); err != nil {
		return nil, err
	}
	return cfg, nil
}

func applyEnv(c *Config) {
	if v := strings.TrimSpace(os.Getenv("GATEWAY_ADDR")); v != "" {
		c.Server.Addr = v
	}
	if v := strings.TrimSpace(os.Getenv("GATEWAY_PORT")); v != "" {
		if n, err := strconv.Atoi(v); err == nil {
			c.Server.Port = n
		}
	}
	if v := strings.TrimSpace(os.Getenv("CORS_ALLOWED_ORIGINS")); v != "" {
		c.CORS.AllowedOriginPatterns = splitList(v)
	}
	if v, ok := os.LookupEnv("CORS_ALLOW_CREDENTIALS"); ok {
		c.CORS.AllowCredentials = parseBool(v, c.CORS.AllowCredentials)
	}
	if v := strings.TrimSpace(os.Getenv("NACOS_SERVER_ADDR")); v != "" {
		c.Discovery.NacosAddr = v
	}
	if v := strings.TrimSpace(os.Getenv("NACOS_NAMESPACE")); v != "" {
		c.Discovery.Namespace = v
	}
	if v, ok := os.LookupEnv("NACOS_DISCOVERY_ENABLED"); ok {
		c.Discovery.Enabled = parseBool(v, c.Discovery.Enabled)
	}
	if v := strings.TrimSpace(os.Getenv("NACOS_REFRESH_SEC")); v != "" {
		if n, err := strconv.Atoi(v); err == nil && n > 0 {
			c.Discovery.RefreshSec = n
		}
	}
}

func (c *Config) validate() error {
	if c.Server.Port <= 0 || c.Server.Port > 65535 {
		return fmt.Errorf("invalid server.port %d", c.Server.Port)
	}
	if c.Server.ReadHeaderTimeoutSec <= 0 {
		c.Server.ReadHeaderTimeoutSec = 10
	}
	if c.Server.IdleTimeoutSec <= 0 {
		c.Server.IdleTimeoutSec = 120
	}
	if c.Server.ShutdownTimeoutSec <= 0 {
		c.Server.ShutdownTimeoutSec = 15
	}
	if c.Discovery.RefreshSec <= 0 {
		c.Discovery.RefreshSec = 5
	}
	if c.CORS.MaxAgeSec <= 0 {
		c.CORS.MaxAgeSec = 1800
	}
	if c.Trusted.InternalTokenHeader == "" {
		c.Trusted.InternalTokenHeader = "X-Internal-Token"
	}
	if c.Trusted.TenantHeader == "" {
		c.Trusted.TenantHeader = "X-Tenant-Id"
	}
	if c.Trusted.InternalTokenEnv == "" {
		c.Trusted.InternalTokenEnv = "INTERNAL_TOKEN"
	}
	if len(c.Routes) == 0 {
		return fmt.Errorf("routes must not be empty")
	}
	seen := make(map[string]bool, len(c.Routes))
	for i := range c.Routes {
		r := &c.Routes[i]
		if r.ID == "" {
			r.ID = fmt.Sprintf("route-%d", i)
		}
		if seen[r.ID] {
			return fmt.Errorf("duplicate route id %q", r.ID)
		}
		seen[r.ID] = true
		if len(r.Paths) == 0 {
			return fmt.Errorf("route %q has no paths", r.ID)
		}
		if strings.TrimSpace(r.Upstream) == "" {
			return fmt.Errorf("route %q has no upstream", r.ID)
		}
	}
	return nil
}

func splitList(v string) []string {
	parts := strings.Split(v, ",")
	out := make([]string, 0, len(parts))
	for _, p := range parts {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

func parseBool(v string, fallback bool) bool {
	switch strings.ToLower(strings.TrimSpace(v)) {
	case "1", "true", "yes", "on":
		return true
	case "0", "false", "no", "off":
		return false
	default:
		return fallback
	}
}

// upstreamOverridesFromEnv 把 UPSTREAM_AUTH_SERVICE=http://127.0.0.1:8082
// 转成 auth-service → http://127.0.0.1:8082，优先级高于 Nacos 和静态表。
func upstreamOverridesFromEnv() (map[string]string, error) {
	out := make(map[string]string)
	for _, kv := range os.Environ() {
		key, value, ok := strings.Cut(kv, "=")
		if !ok || strings.TrimSpace(value) == "" || !strings.HasPrefix(key, "UPSTREAM_") {
			continue
		}
		service := strings.ToLower(strings.ReplaceAll(strings.TrimPrefix(key, "UPSTREAM_"), "_", "-"))
		if _, err := parseTargetURL(value); err != nil {
			return nil, fmt.Errorf("%s: %w", key, err)
		}
		out[service] = strings.TrimSpace(value)
	}
	if len(out) == 0 {
		return nil, nil
	}
	return out, nil
}

// parseTargetURL 校验并规范化上游地址，兼容不带 scheme 的 host:port。
func parseTargetURL(raw string) (*url.URL, error) {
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
