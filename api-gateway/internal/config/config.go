// Package config 定义网关的配置：端口、CORS 白名单、路由表、上游地址与可信头治理。
//
// 默认值写在代码里，用环境变量覆盖（名字与 docker-compose 一致），
// 所以不需要额外的配置文件。
package config

import (
	"os"
	"strconv"
	"strings"
)

// Config 是网关运行所需的全部配置。
type Config struct {
	Addr       string
	Port       int
	CORS       []string // 允许的来源
	CORSMaxAge int

	NacosAddr      string
	NacosNamespace string
	NacosEnabled   bool
	RefreshSec     int

	InternalTokenHeader string
	TenantHeader        string
	InternalTokenEnv    string

	Routes    []Route
	Upstreams map[string]string // UPSTREAM_* 覆盖，优先级最高
	Statics   map[string]string // Nacos 不可用时的兜底地址
}

// Route 是路由表的一行。Paths 支持 /**、/* 和精确匹配，先匹配先生效。
type Route struct {
	ID          string
	Paths       []string
	Service     string // Nacos 服务名
	StripPrefix string // 转发前去掉的前缀
	AddPrefix   string // 去掉后加上的前缀
}

// Load 先取默认值，再用环境变量逐项覆盖。
func Load() *Config {
	cfg := defaults()

	if v := os.Getenv("GATEWAY_ADDR"); v != "" {
		cfg.Addr = v
	}
	if v := os.Getenv("GATEWAY_PORT"); v != "" {
		if n, err := strconv.Atoi(v); err == nil {
			cfg.Port = n
		}
	}
	if v := os.Getenv("CORS_ALLOWED_ORIGINS"); v != "" {
		cfg.CORS = splitList(v)
	}
	if v := os.Getenv("NACOS_SERVER_ADDR"); v != "" {
		cfg.NacosAddr = v
	}
	if v := os.Getenv("NACOS_NAMESPACE"); v != "" {
		cfg.NacosNamespace = v
	}
	if v := os.Getenv("NACOS_DISCOVERY_ENABLED"); v != "" {
		cfg.NacosEnabled = parseBool(v, cfg.NacosEnabled)
	}
	if v := os.Getenv("NACOS_REFRESH_SEC"); v != "" {
		if n, err := strconv.Atoi(v); err == nil && n > 0 {
			cfg.RefreshSec = n
		}
	}
	return cfg
}

func defaults() *Config {
	return &Config{
		Port:                8080,
		CORS:                []string{"http://localhost:5173", "http://localhost:3000", "http://localhost:8081"},
		CORSMaxAge:          1800,
		NacosAddr:           "nacos:8848",
		NacosEnabled:        true,
		RefreshSec:          5,
		InternalTokenHeader: "X-Internal-Token",
		TenantHeader:        "X-Tenant-Id",
		InternalTokenEnv:    "INTERNAL_TOKEN",
		Routes:              defaultRoutes(),
		Statics:             defaultStatics(),
		Upstreams:           upstreamOverrides(),
	}
}

// defaultRoutes 与旧 Spring Cloud Gateway 的 application.yml 一一对应，顺序也一致。
func defaultRoutes() []Route {
	simple := func(id, service string, paths ...string) Route {
		return Route{ID: id, Paths: paths, Service: service}
	}
	return []Route{
		simple("auth", "auth-service", "/api/auth/**"),
		simple("review", "review-service", "/api/reviews/**"),
		simple("cases-alerts", "case-service", "/api/cases/alerts", "/api/cases/alerts/**"),
		simple("analytics", "analytics-service", "/api/cases/trends/**", "/api/cases/clusters", "/api/cases/models/**"),
		simple("cases-report", "case-service", "/api/cases/*/report"),
		simple("cases-detail", "case-service", "/api/cases/*/signal", "/api/cases/*/explain"),
		simple("cases-wild", "case-service", "/api/cases/*"),
		simple("cases", "case-service", "/api/cases/**"),
		simple("patients", "case-service", "/api/patients/**"),
		simple("devices", "case-service", "/api/devices/**"),
		simple("collections", "case-service", "/api/collections/**"),
		simple("advice", "case-service", "/api/advice/**"),
		simple("feedback", "case-service", "/api/feedback/**"),
		simple("followups", "case-service", "/api/followups/**"),
		simple("diagnosis", "case-service", "/api/diagnosis/**"),
		simple("worklist", "case-service", "/api/worklist/**"),
		simple("health", "case-service", "/health"),
		{ID: "agent", Paths: []string{"/api/agent/**"}, Service: "agent-service", StripPrefix: "/api/agent", AddPrefix: "/v1"},
		{ID: "agent-ws", Paths: []string{"/ws/agent/**"}, Service: "agent-service"},
	}
}

func defaultStatics() map[string]string {
	return map[string]string{
		"auth-service":      "http://auth-service:8082",
		"case-service":      "http://case-service:8081",
		"review-service":    "http://review-service:8083",
		"analytics-service": "http://analytics-service:8084",
		"report-service":    "http://report-service:8085",
		"agent-service":     "http://agent-service:8001",
	}
}

// upstreamOverrides 把 UPSTREAM_AUTH_SERVICE 这类变量转成服务名到地址的映射。
func upstreamOverrides() map[string]string {
	out := map[string]string{}
	for _, kv := range os.Environ() {
		key, value, ok := strings.Cut(kv, "=")
		if !ok || !strings.HasPrefix(key, "UPSTREAM_") || strings.TrimSpace(value) == "" {
			continue
		}
		name := strings.ReplaceAll(strings.ToLower(strings.TrimPrefix(key, "UPSTREAM_")), "_", "-")
		out[name] = strings.TrimSpace(value)
	}
	return out
}

func splitList(v string) []string {
	out := []string{}
	for _, p := range strings.Split(v, ",") {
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
