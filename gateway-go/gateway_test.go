package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	config "github.com/go-kratos/gateway/api/gateway/config/v1"
	"github.com/go-kratos/gateway/client"
	"github.com/go-kratos/gateway/middleware"
	gwproxy "github.com/go-kratos/gateway/proxy"
)

type roundTripperFunc func(*http.Request) (*http.Response, error)

func (f roundTripperFunc) RoundTrip(r *http.Request) (*http.Response, error) {
	return f(r)
}

func emptyResponse() *http.Response {
	return &http.Response{
		StatusCode: http.StatusOK,
		Header:     make(http.Header),
		Body:       io.NopCloser(strings.NewReader("")),
	}
}

func TestTranslatePath(t *testing.T) {
	tests := map[string]string{
		"/api/auth/**":                "/api/auth/{path:.*}",
		"/api/cases/alerts":           "/api/cases/alerts",
		"/api/cases/alerts/**":        "/api/cases/alerts/{path:.*}",
		"/api/cases/*/report":         "/api/cases/{p0}/report",
		"/api/cases/*":                "/api/cases/{p0}",
		"/api/cases/**":               "/api/cases/{path:.*}",
		"/ws/agent/**":                "/ws/agent/{path:.*}",
		"/api/agent/diagnosis/stream": "/api/agent/diagnosis/stream",
		"/health":                     "/health",
		"/":                           "/",
	}
	for in, want := range tests {
		if got := translatePath(in); got != want {
			t.Errorf("translatePath(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestCORSHostPattern(t *testing.T) {
	tests := map[string]string{
		"http://localhost:5173":     "localhost",
		"http://localhost:3000":     "localhost",
		"https://admin.example.com": "admin.example.com",
		"http://*.example.com":      "*.example.com",
		"*":                         "*",
		"localhost:8081":            "localhost",
	}
	for in, want := range tests {
		if got := corsHostPattern(in); got != want {
			t.Errorf("corsHostPattern(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestAgentRewritePath(t *testing.T) {
	tests := map[string]string{
		"/api/agent":                  "/v1",
		"/api/agent/diagnosis":        "/v1/diagnosis",
		"/api/agent/diagnosis/stream": "/v1/diagnosis/stream",
		"/api/auth/login":             "/api/auth/login",
		"/ws/agent/42":                "/ws/agent/42",
	}
	for in, want := range tests {
		if got := agentRewritePath(in); got != want {
			t.Errorf("agentRewritePath(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestUpstreamTarget(t *testing.T) {
	cfg := defaultConfig()

	got, err := upstreamTarget(cfg, "nacos://auth-service")
	if err != nil {
		t.Fatal(err)
	}
	if got != "discovery:///auth-service" {
		t.Errorf("discovery target = %q", got)
	}

	cfg.Discovery.Enabled = false
	got, err = upstreamTarget(cfg, "nacos://auth-service")
	if err != nil {
		t.Fatal(err)
	}
	if got != "auth-service:8082" {
		t.Errorf("static target = %q", got)
	}

	got, err = upstreamTarget(cfg, "http://127.0.0.1:9999")
	if err != nil {
		t.Fatal(err)
	}
	if got != "127.0.0.1:9999" {
		t.Errorf("fixed target = %q", got)
	}
}

func TestBuildGatewayConfig(t *testing.T) {
	cfg := defaultConfig()
	gw, err := buildGatewayConfig(cfg)
	if err != nil {
		t.Fatal(err)
	}
	if len(gw.Endpoints) != 24 {
		t.Errorf("endpoints = %d, want 24", len(gw.Endpoints))
	}

	names := make(map[string]bool)
	for _, m := range gw.Middlewares {
		names[m.Name] = true
	}
	for _, want := range []string{"trusted_headers", "request_id", "agent_rewrite", "logging", "cors"} {
		if !names[want] {
			t.Errorf("missing middleware %q", want)
		}
	}

	var stream, ws *config.Endpoint
	for _, e := range gw.Endpoints {
		switch e.Path {
		case "/api/agent/diagnosis/stream":
			stream = e
		case "/ws/agent/{path:.*}":
			ws = e
		}
	}
	if stream == nil || !stream.Stream {
		t.Errorf("SSE endpoint should be a stream endpoint: %+v", stream)
	}
	if ws == nil || !ws.Stream {
		t.Errorf("WebSocket endpoint should be a stream endpoint: %+v", ws)
	}
	if stream != nil && stream.Backends[0].Target != "discovery:///agent-service" {
		t.Errorf("stream backend = %q", stream.Backends[0].Target)
	}
}

func TestHealthEndpoint(t *testing.T) {
	cfg := defaultConfig()
	cfg.Discovery.Enabled = false
	discovery, err := newServiceDiscovery(cfg, testLogger())
	if err != nil {
		t.Fatal(err)
	}

	proxy := http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusTeapot)
	})
	handler := newOuterGateway(proxy, cfg, discovery, testLogger())

	req := httptest.NewRequest(http.MethodGet, "/actuator/health", nil)
	rec := httptest.NewRecorder()
	handler.ServeHTTP(rec, req)
	if rec.Code != http.StatusOK {
		t.Fatalf("health status = %d, want 200", rec.Code)
	}
	var body map[string]any
	if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil {
		t.Fatal(err)
	}
	if body["status"] != "UP" {
		t.Errorf("health body = %v", body)
	}

	req = httptest.NewRequest(http.MethodGet, "/api/auth/login", nil)
	rec = httptest.NewRecorder()
	handler.ServeHTTP(rec, req)
	if rec.Code != http.StatusTeapot {
		t.Errorf("proxy passthrough status = %d, want 418", rec.Code)
	}
}

func TestRequestIDMiddleware(t *testing.T) {
	mw, err := requestID(nil)
	if err != nil {
		t.Fatal(err)
	}

	var seen *http.Request
	rt := mw.Process(roundTripperFunc(func(r *http.Request) (*http.Response, error) {
		seen = r
		return emptyResponse(), nil
	}))

	req := httptest.NewRequest(http.MethodGet, "/api/auth/me", nil)
	req.Header.Set("X-Request-Id", "req-abc")
	resp, err := rt.RoundTrip(req)
	if err != nil {
		t.Fatal(err)
	}
	if got := seen.Header.Get("X-Request-Id"); got != "req-abc" {
		t.Errorf("upstream X-Request-Id = %q", got)
	}
	if got := resp.Header.Get("X-Request-Id"); got != "req-abc" {
		t.Errorf("response X-Request-Id = %q", got)
	}
	if tp := seen.Header.Get("Traceparent"); !traceparentRe.MatchString(tp) {
		t.Errorf("upstream Traceparent = %q, want valid W3C traceparent", tp)
	}
}

func TestTrustedHeadersMiddleware(t *testing.T) {
	old := trustedSettings
	t.Cleanup(func() { trustedSettings = old })

	trustedSettings = TrustedConfig{
		InternalTokenHeader: "X-Internal-Token",
		TenantHeader:        "X-Tenant-Id",
		InternalTokenEnv:    "INTERNAL_TOKEN",
		InternalTokenRoutes: []string{"/api/agent/", "/ws/agent/"},
	}
	t.Setenv("INTERNAL_TOKEN", "trusted-token")

	mw, err := trustedHeaders(nil)
	if err != nil {
		t.Fatal(err)
	}

	run := func(path string) *http.Request {
		var seen *http.Request
		rt := mw.Process(roundTripperFunc(func(r *http.Request) (*http.Response, error) {
			seen = r
			return emptyResponse(), nil
		}))
		req := httptest.NewRequest(http.MethodGet, path, nil)
		req.Header.Set("X-Internal-Token", "forged")
		req.Header.Set("X-Tenant-Id", "forged-tenant")
		if _, err := rt.RoundTrip(req); err != nil {
			t.Fatal(err)
		}
		return seen
	}

	agent := run("/api/agent/diagnosis")
	if got := agent.Header.Get("X-Internal-Token"); got != "trusted-token" {
		t.Errorf("agent X-Internal-Token = %q", got)
	}
	if got := agent.Header.Get("X-Tenant-Id"); got != "" {
		t.Errorf("agent X-Tenant-Id = %q, want stripped", got)
	}

	auth := run("/api/auth/login")
	if got := auth.Header.Get("X-Internal-Token"); got != "" {
		t.Errorf("auth X-Internal-Token = %q, want stripped", got)
	}
	if got := auth.Header.Get("X-Tenant-Id"); got != "" {
		t.Errorf("auth X-Tenant-Id = %q, want stripped", got)
	}
}

func TestAgentRewriteMiddleware(t *testing.T) {
	mw, err := agentRewrite(nil)
	if err != nil {
		t.Fatal(err)
	}

	var seen *http.Request
	rt := mw.Process(roundTripperFunc(func(r *http.Request) (*http.Response, error) {
		seen = r
		return emptyResponse(), nil
	}))
	req := httptest.NewRequest(http.MethodPost, "/api/agent/diagnosis/stream?x=1", nil)
	if _, err := rt.RoundTrip(req); err != nil {
		t.Fatal(err)
	}
	if seen.URL.Path != "/v1/diagnosis/stream" {
		t.Errorf("upstream path = %q, want /v1/diagnosis/stream", seen.URL.Path)
	}
	if seen.URL.RawQuery != "x=1" {
		t.Errorf("upstream query = %q, want x=1", seen.URL.RawQuery)
	}
}

func TestGatewayIntegrationStatic(t *testing.T) {
	old := trustedSettings
	t.Cleanup(func() { trustedSettings = old })
	t.Setenv("INTERNAL_TOKEN", "integration-token")

	var seen *http.Request
	sseRelease := make(chan struct{})
	wsSeen := make(chan *http.Request, 1)
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.EqualFold(r.Header.Get("Connection"), "Upgrade") &&
			strings.EqualFold(r.Header.Get("Upgrade"), "websocket") {
			select {
			case wsSeen <- r.Clone(r.Context()):
			default:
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
			return
		}

		seen = r.Clone(r.Context())
		if r.URL.Query().Get("sse") == "1" {
			w.Header().Set("Content-Type", "text/event-stream")
			w.WriteHeader(http.StatusOK)
			flusher, _ := w.(http.Flusher)
			_, _ = io.WriteString(w, "data: first\n\n")
			if flusher != nil {
				flusher.Flush()
			}
			<-sseRelease
			_, _ = io.WriteString(w, "data: second\n\n")
			if flusher != nil {
				flusher.Flush()
			}
			return
		}
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"path":"` + r.URL.Path + `"}`))
	}))
	defer upstream.Close()

	cfg := defaultConfig()
	cfg.Discovery.Enabled = false
	for name := range cfg.Upstreams {
		cfg.Upstreams[name] = upstream.URL
	}
	configureTrusted(cfg.Trusted)

	discovery, err := newServiceDiscovery(cfg, testLogger())
	if err != nil {
		t.Fatal(err)
	}
	clientFactory := client.NewFactory(discovery)
	p, err := gwproxy.New(clientFactory, middleware.Create)
	if err != nil {
		t.Fatal(err)
	}
	gwCfg, err := buildGatewayConfig(cfg)
	if err != nil {
		t.Fatal(err)
	}
	if err := p.Update(client.NewBuildContext(gwCfg), gwCfg); err != nil {
		t.Fatal(err)
	}

	srv := httptest.NewServer(newOuterGateway(p, cfg, discovery, testLogger()))
	defer srv.Close()

	req, _ := http.NewRequest(http.MethodPost, srv.URL+"/api/agent/diagnosis/stream?x=1", strings.NewReader("{}"))
	req.Header.Set("X-Internal-Token", "forged")
	req.Header.Set("X-Tenant-Id", "forged-tenant")
	req.Header.Set("X-Request-Id", "req-integration")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", resp.StatusCode)
	}
	if got := resp.Header.Get("X-Request-Id"); got != "req-integration" {
		t.Errorf("response X-Request-Id = %q", got)
	}
	if seen == nil {
		t.Fatal("upstream was not called")
	}
	if seen.URL.Path != "/v1/diagnosis/stream" {
		t.Errorf("upstream path = %q, want /v1/diagnosis/stream", seen.URL.Path)
	}
	if got := seen.Header.Get("X-Internal-Token"); got != "integration-token" {
		t.Errorf("upstream X-Internal-Token = %q", got)
	}
	if got := seen.Header.Get("X-Tenant-Id"); got != "" {
		t.Errorf("upstream X-Tenant-Id = %q, want stripped", got)
	}

	// 默认路由表里的 /api/cases/trends/** 必须先于 /api/cases/** 命中。
	caseResp, err := http.Get(srv.URL + "/api/cases/trends/daily")
	if err != nil {
		t.Fatal(err)
	}
	caseBody, _ := io.ReadAll(caseResp.Body)
	caseResp.Body.Close()
	if !strings.Contains(string(caseBody), "/api/cases/trends/daily") {
		t.Errorf("case trends upstream body = %q", caseBody)
	}

	// SSE：第一块必须在第二块产生前就到达客户端，否则说明网关缓冲了流。
	sseResp, err := http.Get(srv.URL + "/api/agent/diagnosis/stream?sse=1")
	if err != nil {
		t.Fatal(err)
	}
	sseReader := bufio.NewReader(sseResp.Body)
	firstChunk := make(chan string, 1)
	go func() {
		line, _ := sseReader.ReadString('\n')
		firstChunk <- line
	}()
	select {
	case line := <-firstChunk:
		if !strings.Contains(line, "first") {
			t.Errorf("SSE first line = %q", line)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("SSE first chunk was buffered by the gateway")
	}
	close(sseRelease)
	rest, err := io.ReadAll(sseReader)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(string(rest), "second") {
		t.Errorf("SSE remaining body = %q", rest)
	}
	sseResp.Body.Close()

	preflight, _ := http.NewRequest(http.MethodOptions, srv.URL+"/api/agent/diagnosis/stream", nil)
	preflight.Header.Set("Origin", "http://localhost:5173")
	preflight.Header.Set("Access-Control-Request-Method", "POST")
	preflightResp, err := http.DefaultClient.Do(preflight)
	if err != nil {
		t.Fatal(err)
	}
	defer preflightResp.Body.Close()
	if preflightResp.StatusCode != http.StatusOK {
		t.Errorf("preflight status = %d, want 200", preflightResp.StatusCode)
	}
	if got := preflightResp.Header.Get("Access-Control-Allow-Origin"); got != "http://localhost:5173" {
		t.Errorf("preflight ACAO = %q", got)
	}
	if got := preflightResp.Header.Get("Access-Control-Allow-Credentials"); got != "true" {
		t.Errorf("preflight ACAC = %q", got)
	}

	denied, _ := http.NewRequest(http.MethodOptions, srv.URL+"/api/agent/diagnosis/stream", nil)
	denied.Header.Set("Origin", "http://evil.example.com")
	denied.Header.Set("Access-Control-Request-Method", "POST")
	deniedResp, err := http.DefaultClient.Do(denied)
	if err != nil {
		t.Fatal(err)
	}
	defer deniedResp.Body.Close()
	if deniedResp.StatusCode != http.StatusForbidden {
		t.Errorf("denied preflight status = %d, want 403", deniedResp.StatusCode)
	}

	// WebSocket：网关库的 stream 模式要能把 101 升级和后续字节原样透传。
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
	select {
	case got := <-wsSeen:
		if got.URL.Path != "/ws/agent/42" {
			t.Errorf("ws upstream path = %q", got.URL.Path)
		}
		if token := got.Header.Get("X-Internal-Token"); token != "integration-token" {
			t.Errorf("ws upstream X-Internal-Token = %q", token)
		}
	case <-time.After(time.Second):
		t.Fatal("ws upstream was not called")
	}
}
