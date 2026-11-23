package main

import (
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"net/url"
	"sync/atomic"
	"testing"
	"time"
)

func TestNacosResolverFetchAndCache(t *testing.T) {
	var calls atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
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

	r, err := newNacosResolver(DiscoveryConfig{
		NacosAddr: srv.URL, Namespace: "dev", Enabled: true, RefreshSec: 60,
	}, discardLogger())
	if err != nil {
		t.Fatal(err)
	}

	urls, err := r.Resolve(context.Background(), "auth-service")
	if err != nil {
		t.Fatal(err)
	}
	if len(urls) != 2 {
		t.Fatalf("got %d urls, want 2: %v", len(urls), urls)
	}
	if urls[0].String() != "http://10.0.0.1:8082" || urls[1].String() != "http://10.0.0.2:8082" {
		t.Fatalf("unexpected urls (want sorted): %v", urls)
	}

	if _, err := r.Resolve(context.Background(), "auth-service"); err != nil {
		t.Fatal(err)
	}
	if got := calls.Load(); got != 1 {
		t.Errorf("nacos calls = %d, want 1 (cached)", got)
	}
}

func TestNacosResolverStaleOnError(t *testing.T) {
	var fail atomic.Bool
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if fail.Load() {
			http.Error(w, "boom", http.StatusInternalServerError)
			return
		}
		fmt.Fprint(w, `{"hosts":[{"ip":"10.0.0.1","port":8082,"healthy":true,"enabled":true}]}`)
	}))
	defer srv.Close()

	r, err := newNacosResolver(DiscoveryConfig{NacosAddr: srv.URL, Enabled: true, RefreshSec: 60}, discardLogger())
	if err != nil {
		t.Fatal(err)
	}
	r.ttl = time.Millisecond

	if _, err := r.Resolve(context.Background(), "case-service"); err != nil {
		t.Fatal(err)
	}
	fail.Store(true)
	time.Sleep(5 * time.Millisecond)

	urls, err := r.Resolve(context.Background(), "case-service")
	if err != nil {
		t.Fatalf("expected stale instances, got error %v", err)
	}
	if len(urls) != 1 || urls[0].String() != "http://10.0.0.1:8082" {
		t.Fatalf("unexpected stale urls: %v", urls)
	}
}

func TestNacosResolverNoInstances(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprint(w, `{"hosts":[]}`)
	}))
	defer srv.Close()

	r, _ := newNacosResolver(DiscoveryConfig{NacosAddr: srv.URL, Enabled: true, RefreshSec: 60}, discardLogger())
	if _, err := r.Resolve(context.Background(), "nobody"); err == nil {
		t.Fatal("expected error for empty instance list")
	}
}

func TestNacosResolverRequiresAddress(t *testing.T) {
	if _, err := newNacosResolver(DiscoveryConfig{}, discardLogger()); err == nil {
		t.Fatal("expected error for empty nacos address")
	}
}

func TestStaticResolver(t *testing.T) {
	u, err := parseFixedURL("http://case-service:8081")
	if err != nil {
		t.Fatal(err)
	}
	r := newStaticResolver(map[string]*url.URL{"case-service": u})
	urls, err := r.Resolve(context.Background(), "case-service")
	if err != nil {
		t.Fatal(err)
	}
	if len(urls) != 1 || urls[0] != u {
		t.Fatalf("unexpected urls: %v", urls)
	}
	if _, err := r.Resolve(context.Background(), "missing"); err == nil {
		t.Fatal("expected error for unknown service")
	}
}

func TestUpstreamOverridesFromEnv(t *testing.T) {
	t.Setenv("UPSTREAM_CASE_SERVICE", "127.0.0.1:18081")
	t.Setenv("UPSTREAM_AGENT_SERVICE", "http://127.0.0.1:18001")

	overrides, err := upstreamOverridesFromEnv()
	if err != nil {
		t.Fatal(err)
	}
	if got := overrides["case-service"].String(); got != "http://127.0.0.1:18081" {
		t.Errorf("case-service override = %q", got)
	}
	if got := overrides["agent-service"].String(); got != "http://127.0.0.1:18001" {
		t.Errorf("agent-service override = %q", got)
	}
}
