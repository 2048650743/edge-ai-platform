package main

import (
	"os"
	"path/filepath"
	"testing"
)

func TestLoadConfigDefaults(t *testing.T) {
	t.Setenv("GATEWAY_CONFIG", "")
	cfg, err := loadConfig()
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Server.Port != 8080 {
		t.Errorf("port = %d, want 8080", cfg.Server.Port)
	}
	if !cfg.Discovery.Enabled || cfg.Discovery.NacosAddr != "nacos:8848" {
		t.Errorf("unexpected discovery defaults: %+v", cfg.Discovery)
	}
	if len(cfg.Routes) != 20 {
		t.Errorf("routes = %d, want 20", len(cfg.Routes))
	}
	if !cfg.CORS.AllowCredentials {
		t.Error("allowCredentials should default to true")
	}
}

func TestLoadConfigEnvOverrides(t *testing.T) {
	t.Setenv("GATEWAY_CONFIG", "")
	t.Setenv("GATEWAY_PORT", "9090")
	t.Setenv("CORS_ALLOWED_ORIGINS", "https://a.example.com, https://b.example.com")
	t.Setenv("CORS_ALLOW_CREDENTIALS", "false")
	t.Setenv("NACOS_SERVER_ADDR", "127.0.0.1:8848")
	t.Setenv("NACOS_NAMESPACE", "dev")
	t.Setenv("NACOS_DISCOVERY_ENABLED", "false")

	cfg, err := loadConfig()
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Server.Port != 9090 {
		t.Errorf("port = %d, want 9090", cfg.Server.Port)
	}
	if len(cfg.CORS.AllowedOriginPatterns) != 2 || cfg.CORS.AllowedOriginPatterns[0] != "https://a.example.com" {
		t.Errorf("origins = %v", cfg.CORS.AllowedOriginPatterns)
	}
	if cfg.CORS.AllowCredentials {
		t.Error("allowCredentials should be false")
	}
	if cfg.Discovery.Enabled {
		t.Error("discovery should be disabled")
	}
	if cfg.Discovery.Namespace != "dev" || cfg.Discovery.NacosAddr != "127.0.0.1:8848" {
		t.Errorf("discovery = %+v", cfg.Discovery)
	}
}

func TestLoadConfigFilePartialOverride(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "gateway.json")
	body := `{
		"server": {"port": 9091},
		"routes": [
			{"id": "only-route", "paths": ["/x/**"], "upstream": "http://127.0.0.1:1"}
		]
	}`
	if err := os.WriteFile(path, []byte(body), 0o600); err != nil {
		t.Fatal(err)
	}
	t.Setenv("GATEWAY_CONFIG", path)

	cfg, err := loadConfig()
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Server.Port != 9091 {
		t.Errorf("port = %d, want 9091", cfg.Server.Port)
	}
	if len(cfg.Routes) != 1 || cfg.Routes[0].ID != "only-route" {
		t.Errorf("routes = %+v", cfg.Routes)
	}
	// 文件没写的字段继续用默认值
	if len(cfg.Upstreams) == 0 || cfg.Trusted.InternalTokenHeader != "X-Internal-Token" {
		t.Errorf("partial override lost defaults: %+v", cfg.Upstreams)
	}
}

func TestLoadConfigRejectsBadFile(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "bad.json")
	if err := os.WriteFile(path, []byte("{not json"), 0o600); err != nil {
		t.Fatal(err)
	}
	t.Setenv("GATEWAY_CONFIG", path)
	if _, err := loadConfig(); err == nil {
		t.Fatal("expected error for malformed config file")
	}
}

func TestValidateRejectsDuplicateRouteIDs(t *testing.T) {
	cfg := defaultConfig()
	cfg.Routes = []RouteConfig{
		{ID: "dup", Paths: []string{"/a/**"}, Upstream: "http://a:1"},
		{ID: "dup", Paths: []string{"/b/**"}, Upstream: "http://b:1"},
	}
	if err := cfg.validate(); err == nil {
		t.Fatal("expected duplicate route id error")
	}
}
