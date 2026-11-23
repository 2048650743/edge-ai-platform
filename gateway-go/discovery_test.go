package main

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"
)

func testLogger() *slog.Logger {
	return slog.New(slog.NewTextHandler(io.Discard, &slog.HandlerOptions{Level: slog.LevelError}))
}

func TestServiceDiscoveryNacosFetch(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/nacos/v1/ns/instance/list" {
			t.Errorf("unexpected path %q", r.URL.Path)
		}
		if got := r.URL.Query().Get("serviceName"); got != "auth-service" {
			t.Errorf("serviceName = %q", got)
		}
		if got := r.URL.Query().Get("healthyOnly"); got != "true" {
			t.Errorf("healthyOnly = %q", got)
		}
		if got := r.URL.Query().Get("namespaceId"); got != "dev" {
			t.Errorf("namespaceId = %q", got)
		}
		fmt.Fprint(w, `{"hosts":[
			{"ip":"10.0.0.2","port":8082,"healthy":true,"enabled":true},
			{"ip":"10.0.0.1","port":8082,"healthy":true,"enabled":true},
			{"ip":"10.0.0.3","port":8082,"healthy":false,"enabled":true},
			{"ip":"10.0.0.4","port":8082,"healthy":true,"enabled":false}
		]}`)
	}))
	defer srv.Close()

	cfg := defaultConfig()
	cfg.Discovery = DiscoveryConfig{NacosAddr: srv.URL, Namespace: "dev", Enabled: true, RefreshSec: 60}
	cfg.Upstreams = map[string]string{}
	d, err := newServiceDiscovery(cfg, testLogger())
	if err != nil {
		t.Fatal(err)
	}

	instances, err := d.GetService(context.Background(), "auth-service")
	if err != nil {
		t.Fatal(err)
	}
	if len(instances) != 2 {
		t.Fatalf("got %d instances, want 2: %v", len(instances), instances)
	}
	if got := instances[0].Endpoints[0]; got != "http://10.0.0.1:8082" {
		t.Errorf("first endpoint = %q", got)
	}
	if got := instances[1].Endpoints[0]; got != "http://10.0.0.2:8082" {
		t.Errorf("second endpoint = %q", got)
	}
}

func TestServiceDiscoveryStaticFallback(t *testing.T) {
	cfg := defaultConfig()
	cfg.Discovery.Enabled = false
	d, err := newServiceDiscovery(cfg, testLogger())
	if err != nil {
		t.Fatal(err)
	}

	instances, err := d.GetService(context.Background(), "case-service")
	if err != nil {
		t.Fatal(err)
	}
	if len(instances) != 1 {
		t.Fatalf("got %d instances, want 1", len(instances))
	}
	if got := instances[0].Endpoints[0]; got != "http://case-service:8081" {
		t.Errorf("endpoint = %q", got)
	}
	if got := d.Describe(); got != "static" {
		t.Errorf("Describe() = %q, want static", got)
	}
}

func TestServiceDiscoveryEnvOverride(t *testing.T) {
	t.Setenv("UPSTREAM_CASE_SERVICE", "127.0.0.1:18081")
	cfg := defaultConfig()
	cfg.Discovery.Enabled = false
	d, err := newServiceDiscovery(cfg, testLogger())
	if err != nil {
		t.Fatal(err)
	}

	instances, err := d.GetService(context.Background(), "case-service")
	if err != nil {
		t.Fatal(err)
	}
	if got := instances[0].Endpoints[0]; got != "http://127.0.0.1:18081" {
		t.Errorf("endpoint = %q", got)
	}
}

func TestServiceDiscoveryNacosErrorFallsBackToStatic(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		http.Error(w, "boom", http.StatusInternalServerError)
	}))
	defer srv.Close()

	cfg := defaultConfig()
	cfg.Discovery = DiscoveryConfig{NacosAddr: srv.URL, Enabled: true, RefreshSec: 60}
	d, err := newServiceDiscovery(cfg, testLogger())
	if err != nil {
		t.Fatal(err)
	}

	instances, err := d.GetService(context.Background(), "auth-service")
	if err != nil {
		t.Fatal(err)
	}
	if got := instances[0].Endpoints[0]; got != "http://auth-service:8082" {
		t.Errorf("endpoint = %q", got)
	}
}

func TestServiceWatcherSendsInitialInstances(t *testing.T) {
	cfg := defaultConfig()
	cfg.Discovery.Enabled = false
	d, err := newServiceDiscovery(cfg, testLogger())
	if err != nil {
		t.Fatal(err)
	}

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	w, err := d.Watch(ctx, "auth-service")
	if err != nil {
		t.Fatal(err)
	}
	defer w.Stop()

	instances, err := w.Next()
	if err != nil {
		t.Fatal(err)
	}
	if len(instances) != 1 {
		t.Fatalf("got %d instances, want 1", len(instances))
	}
}

func TestUpstreamOverridesFromEnv(t *testing.T) {
	t.Setenv("UPSTREAM_CASE_SERVICE", "127.0.0.1:18081")
	t.Setenv("UPSTREAM_AGENT_SERVICE", "http://127.0.0.1:18001")

	overrides, err := upstreamOverridesFromEnv()
	if err != nil {
		t.Fatal(err)
	}
	if got := overrides["case-service"]; got != "127.0.0.1:18081" {
		t.Errorf("case-service override = %q", got)
	}
	if got := overrides["agent-service"]; got != "http://127.0.0.1:18001" {
		t.Errorf("agent-service override = %q", got)
	}
}
