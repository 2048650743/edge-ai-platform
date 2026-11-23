package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func discardLogger() *slog.Logger {
	return slog.New(slog.NewTextHandler(io.Discard, &slog.HandlerOptions{Level: slog.LevelError}))
}

func testConfig(routes []RouteConfig) *Config {
	cfg := defaultConfig()
	cfg.Discovery.Enabled = false
	cfg.Upstreams = map[string]string{}
	cfg.Routes = routes
	return cfg
}

type echoResponse struct {
	Path string `json:"path"`
	Host string `json:"host"`
}

// echoUpstream 返回请求路径并记录最后一次收到的头，便于断言代理行为。
func echoUpstream(t *testing.T, seen chan<- *http.Request) *httptest.Server {
	t.Helper()
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if seen != nil {
			select {
			case seen <- r.Clone(r.Context()):
			default:
			}
		}
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(echoResponse{Path: r.URL.Path, Host: r.Host})
	}))
	t.Cleanup(srv.Close)
	return srv
}

func startGateway(t *testing.T, cfg *Config) (*Gateway, *httptest.Server) {
	t.Helper()
	gw, err := NewGateway(cfg, discardLogger())
	if err != nil {
		t.Fatalf("NewGateway: %v", err)
	}
	t.Cleanup(gw.Close)
	srv := httptest.NewServer(gw)
	t.Cleanup(srv.Close)
	return gw, srv
}

func TestProxyRewritesAgentPathAndInjectsToken(t *testing.T) {
	seen := make(chan *http.Request, 1)
	upstream := echoUpstream(t, seen)

	cfg := testConfig([]RouteConfig{
		{
			ID: "agent-service-route", Paths: []string{"/api/agent/**"},
			Upstream: upstream.URL, StripPrefix: "/api/agent", AddPrefix: "/v1",
		},
	})
	t.Setenv("INTERNAL_TOKEN", "trusted-internal-token")
	_, srv := startGateway(t, cfg)

	req, _ := http.NewRequest(http.MethodPost, srv.URL+"/api/agent/diagnosis/stream?x=1", strings.NewReader("{}"))
	req.Header.Set("X-Internal-Token", "forged")
	req.Header.Set("X-Tenant-Id", "forged-tenant")
	req.Header.Set("X-Request-Id", "req-abc")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()

	var body echoResponse
	if err := json.NewDecoder(resp.Body).Decode(&body); err != nil {
		t.Fatal(err)
	}
	if body.Path != "/v1/diagnosis/stream" {
		t.Errorf("upstream path = %q, want /v1/diagnosis/stream", body.Path)
	}
	if got := resp.Header.Get("X-Request-Id"); got != "req-abc" {
		t.Errorf("response X-Request-Id = %q, want req-abc", got)
	}
	if vals := resp.Header.Values("X-Request-Id"); len(vals) != 1 {
		t.Errorf("response X-Request-Id values = %v, want exactly one", vals)
	}
	got := <-seen
	if token := got.Header.Get("X-Internal-Token"); token != "trusted-internal-token" {
		t.Errorf("upstream X-Internal-Token = %q, want trusted token", token)
	}
	if tenant := got.Header.Get("X-Tenant-Id"); tenant != "" {
		t.Errorf("upstream X-Tenant-Id = %q, want stripped", tenant)
	}
	if tp := got.Header.Get("Traceparent"); tp == "" || !traceparentRe.MatchString(tp) {
		t.Errorf("upstream Traceparent = %q, want a valid W3C traceparent", tp)
	}
}

func TestProxyStripsTrustedHeadersOnNonAgentRoutes(t *testing.T) {
	seen := make(chan *http.Request, 1)
	upstream := echoUpstream(t, seen)
	cfg := testConfig([]RouteConfig{
		{ID: "auth", Paths: []string{"/api/auth/**"}, Upstream: upstream.URL},
	})
	t.Setenv("INTERNAL_TOKEN", "trusted-internal-token")
	_, srv := startGateway(t, cfg)

	req, _ := http.NewRequest(http.MethodGet, srv.URL+"/api/auth/login", nil)
	req.Header.Set("X-Internal-Token", "forged")
	req.Header.Set("X-Tenant-Id", "tenant-from-client")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()

	got := <-seen
	if token := got.Header.Get("X-Internal-Token"); token != "" {
		t.Errorf("upstream X-Internal-Token = %q, want stripped", token)
	}
	if tenant := got.Header.Get("X-Tenant-Id"); tenant != "" {
		t.Errorf("upstream X-Tenant-Id = %q, want stripped", tenant)
	}
}

func TestPreserveHostHeader(t *testing.T) {
	seen := make(chan *http.Request, 1)
	upstream := echoUpstream(t, seen)
	cfg := testConfig([]RouteConfig{
		{ID: "auth", Paths: []string{"/api/auth/**"}, Upstream: upstream.URL},
	})
	_, srv := startGateway(t, cfg)

	resp, err := http.Get(srv.URL + "/api/auth/me")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()

	got := <-seen
	wantHost := strings.TrimPrefix(srv.URL, "http://")
	if got.Host != wantHost {
		t.Errorf("upstream Host = %q, want %q (PreserveHostHeader)", got.Host, wantHost)
	}
}

func TestCORS(t *testing.T) {
	upstream := echoUpstream(t, nil)
	cfg := testConfig([]RouteConfig{
		{ID: "auth", Paths: []string{"/api/auth/**"}, Upstream: upstream.URL},
	})
	_, srv := startGateway(t, cfg)

	do := func(method, origin, reqMethod string) *http.Response {
		t.Helper()
		req, _ := http.NewRequest(method, srv.URL+"/api/auth/login", nil)
		req.Header.Set("Origin", origin)
		if reqMethod != "" {
			req.Header.Set("Access-Control-Request-Method", reqMethod)
			req.Header.Set("Access-Control-Request-Headers", "authorization,content-type")
		}
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		t.Cleanup(func() { resp.Body.Close() })
		return resp
	}

	preflight := do(http.MethodOptions, "http://localhost:5173", http.MethodPost)
	if preflight.StatusCode != http.StatusNoContent {
		t.Errorf("preflight status = %d, want 204", preflight.StatusCode)
	}
	if got := preflight.Header.Get("Access-Control-Allow-Origin"); got != "http://localhost:5173" {
		t.Errorf("ACAO = %q", got)
	}
	if got := preflight.Header.Get("Access-Control-Allow-Credentials"); got != "true" {
		t.Errorf("ACAC = %q", got)
	}
	if got := preflight.Header.Get("Access-Control-Allow-Methods"); got != http.MethodPost {
		t.Errorf("ACAM = %q", got)
	}

	simple := do(http.MethodGet, "http://localhost:3000", "")
	if got := simple.Header.Get("Access-Control-Allow-Origin"); got != "http://localhost:3000" {
		t.Errorf("simple ACAO = %q", got)
	}

	denied := do(http.MethodOptions, "http://evil.example.com", http.MethodPost)
	if denied.StatusCode != http.StatusForbidden {
		t.Errorf("denied preflight status = %d, want 403", denied.StatusCode)
	}
}

func TestNoRouteReturns404(t *testing.T) {
	cfg := testConfig([]RouteConfig{
		{ID: "auth", Paths: []string{"/api/auth/**"}, Upstream: "http://127.0.0.1:1"},
	})
	_, srv := startGateway(t, cfg)

	resp, err := http.Get(srv.URL + "/nope")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", resp.StatusCode)
	}
}

func TestUpstreamUnavailableReturns502(t *testing.T) {
	cfg := testConfig([]RouteConfig{
		{ID: "auth", Paths: []string{"/api/auth/**"}, Upstream: "http://127.0.0.1:1"},
	})
	_, srv := startGateway(t, cfg)

	resp, err := http.Get(srv.URL + "/api/auth/login")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusBadGateway {
		t.Fatalf("status = %d, want 502", resp.StatusCode)
	}
}

func TestActuatorHealth(t *testing.T) {
	cfg := testConfig([]RouteConfig{
		{ID: "auth", Paths: []string{"/api/auth/**"}, Upstream: "http://127.0.0.1:1"},
	})
	_, srv := startGateway(t, cfg)

	resp, err := http.Get(srv.URL + "/actuator/health")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	var body map[string]any
	if err := json.NewDecoder(resp.Body).Decode(&body); err != nil {
		t.Fatal(err)
	}
	if resp.StatusCode != http.StatusOK || body["status"] != "UP" {
		t.Fatalf("unexpected health response: %d %v", resp.StatusCode, body)
	}
}

func TestGeneratedRequestID(t *testing.T) {
	upstream := echoUpstream(t, nil)
	cfg := testConfig([]RouteConfig{
		{ID: "auth", Paths: []string{"/api/auth/**"}, Upstream: upstream.URL},
	})
	_, srv := startGateway(t, cfg)

	resp, err := http.Get(srv.URL + "/api/auth/me")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	id := resp.Header.Get("X-Request-Id")
	if len(id) != 16 {
		t.Errorf("generated X-Request-Id = %q, want 16 hex chars", id)
	}
}

func TestWebSocketProxy(t *testing.T) {
	type wsSeen struct {
		token string
		path  string
	}
	seen := make(chan wsSeen, 1)
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		select {
		case seen <- wsSeen{token: r.Header.Get("X-Internal-Token"), path: r.URL.Path}:
		default:
		}
		if !headerContainsToken(r.Header, "Connection", "upgrade") {
			http.Error(w, "not an upgrade", http.StatusBadRequest)
			return
		}
		hj, ok := w.(http.Hijacker)
		if !ok {
			http.Error(w, "no hijack", http.StatusInternalServerError)
			return
		}
		conn, rw, err := hj.Hijack()
		if err != nil {
			return
		}
		defer conn.Close()
		_, _ = rw.WriteString("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n")
		_ = rw.Flush()
		buf := make([]byte, 4)
		if _, err := io.ReadFull(rw, buf); err != nil {
			return
		}
		_, _ = rw.Write(buf)
		_ = rw.Flush()
	}))
	defer upstream.Close()

	cfg := testConfig([]RouteConfig{
		{ID: "agent-ws", Paths: []string{"/ws/agent/**"}, Upstream: upstream.URL, WebSocket: true},
	})
	t.Setenv("INTERNAL_TOKEN", "ws-internal-token")
	_, srv := startGateway(t, cfg)

	conn, err := net.Dial("tcp", strings.TrimPrefix(srv.URL, "http://"))
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(5 * time.Second))

	host := strings.TrimPrefix(srv.URL, "http://")
	_, _ = fmt.Fprintf(conn,
		"GET /ws/agent/42 HTTP/1.1\r\nHost: %s\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n"+
			"Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n", host)

	br := bufio.NewReader(conn)
	statusLine, err := br.ReadString('\n')
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(statusLine, "101") {
		t.Fatalf("handshake status = %q, want 101", strings.TrimSpace(statusLine))
	}
	for {
		line, err := br.ReadString('\n')
		if err != nil {
			t.Fatal(err)
		}
		if line == "\r\n" {
			break
		}
	}

	if _, err := conn.Write([]byte("ping")); err != nil {
		t.Fatal(err)
	}
	buf := make([]byte, 4)
	if _, err := io.ReadFull(br, buf); err != nil {
		t.Fatal(err)
	}
	if string(buf) != "ping" {
		t.Fatalf("echo = %q, want ping", string(buf))
	}
	got := <-seen
	if got.token != "ws-internal-token" {
		t.Errorf("ws upstream X-Internal-Token = %q", got.token)
	}
	if got.path != "/ws/agent/42" {
		t.Errorf("ws upstream path = %q, want /ws/agent/42", got.path)
	}
}
