package main

import "testing"

func TestMatchPath(t *testing.T) {
	cases := []struct {
		pattern string
		path    string
		want    bool
	}{
		// /api/auth/**
		{"/api/auth/**", "/api/auth/login", true},
		{"/api/auth/**", "/api/auth/me/avatar", true},
		{"/api/auth/**", "/api/auth", true},
		{"/api/auth/**", "/api/auth/", true},
		{"/api/auth/**", "/api/authx/login", false},

		// 单段通配
		{"/api/cases/*/report", "/api/cases/42/report", true},
		{"/api/cases/*/report", "/api/cases/42/signal", false},
		{"/api/cases/*/report", "/api/cases/42/1/report", false},
		{"/api/cases/*", "/api/cases/42", true},
		{"/api/cases/*", "/api/cases/42/trends", false},

		// 字面量与末尾斜杠
		{"/api/cases/alerts", "/api/cases/alerts", true},
		{"/api/cases/alerts", "/api/cases/alerts/", true},
		{"/api/cases/alerts", "/api/cases/alerts/1", false},
		{"/health", "/health", true},
		{"/health", "/health/", true},
		{"/health", "/healthz", false},

		// agent / ws
		{"/api/agent/**", "/api/agent/diagnosis", true},
		{"/ws/agent/**", "/ws/agent/42", true},
		{"/ws/agent/**", "/ws/agent", true},

		// 大小写敏感
		{"/api/auth/**", "/API/auth/login", false},
	}
	for _, tc := range cases {
		if got := matchPath(tc.pattern, tc.path); got != tc.want {
			t.Errorf("matchPath(%q, %q) = %v, want %v", tc.pattern, tc.path, got, tc.want)
		}
	}
}

func TestRewriteRequestPath(t *testing.T) {
	cfg := RouteConfig{StripPrefix: "/api/agent", AddPrefix: "/v1"}
	cases := map[string]string{
		"/api/agent/diagnosis":        "/v1/diagnosis",
		"/api/agent/diagnosis/stream": "/v1/diagnosis/stream",
		"/api/agent":                  "/v1/",
		"/api/agent/":                 "/v1/",
	}
	for in, want := range cases {
		if got := rewriteRequestPath(cfg, in); got != want {
			t.Errorf("rewriteRequestPath(%q) = %q, want %q", in, got, want)
		}
	}

	if got := rewriteRequestPath(RouteConfig{}, "/api/auth/login"); got != "/api/auth/login" {
		t.Errorf("no-op rewrite changed path to %q", got)
	}
}

func TestParseUpstream(t *testing.T) {
	ref, err := parseUpstream("nacos://auth-service")
	if err != nil {
		t.Fatal(err)
	}
	if ref.service != "auth-service" || ref.fixed != nil {
		t.Fatalf("unexpected ref %+v", ref)
	}

	ref, err = parseUpstream("case-service:8081")
	if err != nil {
		t.Fatal(err)
	}
	if ref.fixed == nil || ref.fixed.String() != "http://case-service:8081" {
		t.Fatalf("unexpected ref %+v", ref)
	}

	ref, err = parseUpstream("ws://agent-service:8001")
	if err != nil {
		t.Fatal(err)
	}
	if ref.fixed.Scheme != "http" {
		t.Fatalf("ws should map to http, got %s", ref.fixed.Scheme)
	}

	if _, err := parseUpstream("   "); err == nil {
		t.Fatal("expected error for empty upstream")
	}
	if _, err := parseUpstream("nacos://"); err == nil {
		t.Fatal("expected error for empty nacos service")
	}
}

func TestMatchOriginPattern(t *testing.T) {
	cases := []struct {
		pattern string
		origin  string
		want    bool
	}{
		{"http://localhost:5173", "http://localhost:5173", true},
		{"http://localhost:5173", "http://localhost:5174", false},
		{"http://*.example.com", "http://app.example.com", true},
		{"http://*.example.com", "https://app.example.com", false},
		{"*", "https://anything.dev", true},
		{"HTTP://LOCALHOST:3000", "http://localhost:3000", true},
	}
	for _, tc := range cases {
		if got := matchOriginPattern(tc.pattern, tc.origin); got != tc.want {
			t.Errorf("matchOriginPattern(%q, %q) = %v, want %v", tc.pattern, tc.origin, got, tc.want)
		}
	}
}

func TestDefaultRoutesCoverLegacyTable(t *testing.T) {
	routes, err := compileRoutes(defaultConfig().Routes)
	if err != nil {
		t.Fatal(err)
	}
	// 关键路径必须命中与 Java 配置一致的上游。
	checks := []struct {
		path  string
		upstr string
		route string
	}{
		{"/api/auth/login", "nacos://auth-service", "auth-service-route"},
		{"/api/reviews/1", "nacos://review-service", "review-service-route"},
		{"/api/cases/alerts", "nacos://case-service", "analytics-service-route-alerts"},
		{"/api/cases/alerts/3", "nacos://case-service", "analytics-service-route-alerts"},
		{"/api/cases/trends/7d", "nacos://analytics-service", "analytics-service-route"},
		{"/api/cases/clusters", "nacos://analytics-service", "analytics-service-route"},
		{"/api/cases/models/abc", "nacos://analytics-service", "analytics-service-route"},
		{"/api/cases/42/report", "nacos://case-service", "case-service-report-route"},
		{"/api/cases/42/signal", "nacos://case-service", "case-service-detail-route"},
		{"/api/cases/42", "nacos://case-service", "case-service-wild-route"},
		{"/api/cases/42/timeline", "nacos://case-service", "case-service-route"},
		{"/api/patients/1", "nacos://case-service", "patient-service-route"},
		{"/api/devices/1", "nacos://case-service", "device-service-route"},
		{"/api/collections/1", "nacos://case-service", "collection-service-route"},
		{"/api/advice/1", "nacos://case-service", "advice-service-route"},
		{"/api/feedback/1", "nacos://case-service", "feedback-service-route"},
		{"/api/followups/1", "nacos://case-service", "followup-service-route"},
		{"/api/diagnosis/1", "nacos://case-service", "diagnosis-service-route"},
		{"/api/worklist", "nacos://case-service", "worklist-service-route"},
		{"/health", "nacos://case-service", "case-service-health"},
		{"/api/agent/diagnosis", "nacos://agent-service", "agent-service-route"},
		{"/ws/agent/42", "nacos://agent-service", "agent-service-ws-route"},
	}
	for _, c := range checks {
		var hit *compiledRoute
		for _, rc := range routes {
			for _, p := range rc.patterns {
				if matchPath(p, c.path) {
					hit = rc
					break
				}
			}
			if hit != nil {
				break
			}
		}
		if hit == nil {
			t.Errorf("%s: no route", c.path)
			continue
		}
		if hit.cfg.ID != c.route || hit.cfg.Upstream != c.upstr {
			t.Errorf("%s: hit %s -> %s, want %s -> %s",
				c.path, hit.cfg.ID, hit.cfg.Upstream, c.route, c.upstr)
		}
	}
}
