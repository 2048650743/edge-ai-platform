package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net"
	"net/http"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

// Resolver 把逻辑服务名解析为一组真实上游地址。
type Resolver interface {
	Resolve(ctx context.Context, service string) ([]*url.URL, error)
	Describe() string
}

// staticResolver 直接查静态地址表，适合没有 Nacos 的小规模部署。
type staticResolver struct {
	upstreams map[string]*url.URL
}

func newStaticResolver(upstreams map[string]*url.URL) *staticResolver {
	return &staticResolver{upstreams: upstreams}
}

func (s *staticResolver) Describe() string { return "static" }

func (s *staticResolver) Resolve(_ context.Context, service string) ([]*url.URL, error) {
	u, ok := s.upstreams[service]
	if !ok || u == nil {
		return nil, fmt.Errorf("no static upstream for service %q", service)
	}
	return []*url.URL{u}, nil
}

// nacosResolver 使用 Nacos v1 OpenAPI 拉取实例列表：
//
//	GET /nacos/v1/ns/instance/list?serviceName=xxx&healthyOnly=true
//
// Nacos 2.x 仍兼容该接口，且不需要引入 gRPC SDK，保持网关零第三方依赖。
// 实例列表带 TTL 缓存，拉取失败时继续使用上一次的列表（stale-on-error）。
type nacosResolver struct {
	base      string
	namespace string
	ttl       time.Duration
	client    *http.Client
	log       *slog.Logger

	mu      sync.Mutex
	entries map[string]*nacosEntry
}

type nacosEntry struct {
	mu      sync.Mutex
	urls    []*url.URL
	expires time.Time
}

func newNacosResolver(cfg DiscoveryConfig, logger *slog.Logger) (*nacosResolver, error) {
	base := strings.TrimSpace(cfg.NacosAddr)
	if base == "" {
		return nil, fmt.Errorf("nacos address is empty")
	}
	if !strings.Contains(base, "://") {
		base = "http://" + base
	}
	u, err := url.Parse(base)
	if err != nil || u.Host == "" {
		return nil, fmt.Errorf("invalid nacos address %q", cfg.NacosAddr)
	}
	base = strings.TrimSuffix(u.String(), "/")

	ttl := time.Duration(cfg.RefreshSec) * time.Second
	if ttl <= 0 {
		ttl = 5 * time.Second
	}

	return &nacosResolver{
		base:      base,
		namespace: strings.TrimSpace(cfg.Namespace),
		ttl:       ttl,
		client:    &http.Client{Timeout: 3 * time.Second},
		log:       logger,
		entries:   make(map[string]*nacosEntry),
	}, nil
}

func (n *nacosResolver) Describe() string { return "nacos" }

func (n *nacosResolver) Resolve(ctx context.Context, service string) ([]*url.URL, error) {
	n.mu.Lock()
	entry, ok := n.entries[service]
	if !ok {
		entry = &nacosEntry{}
		n.entries[service] = entry
	}
	n.mu.Unlock()

	entry.mu.Lock()
	defer entry.mu.Unlock()

	if len(entry.urls) > 0 && time.Now().Before(entry.expires) {
		return entry.urls, nil
	}

	urls, err := n.fetch(ctx, service)
	if err != nil {
		if len(entry.urls) > 0 {
			n.log.Warn("nacos refresh failed, reusing stale instances",
				"service", service, "count", len(entry.urls), "error", err)
			return entry.urls, nil
		}
		return nil, err
	}

	entry.urls = urls
	entry.expires = time.Now().Add(n.ttl)
	return urls, nil
}

type nacosInstanceList struct {
	Hosts []struct {
		IP      string  `json:"ip"`
		Port    int     `json:"port"`
		Healthy bool    `json:"healthy"`
		Enabled bool    `json:"enabled"`
		Weight  float64 `json:"weight"`
	} `json:"hosts"`
}

func (n *nacosResolver) fetch(ctx context.Context, service string) ([]*url.URL, error) {
	q := url.Values{}
	q.Set("serviceName", service)
	q.Set("healthyOnly", "true")
	if n.namespace != "" {
		q.Set("namespaceId", n.namespace)
	}
	endpoint := n.base + "/nacos/v1/ns/instance/list?" + q.Encode()

	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, err
	}
	resp, err := n.client.Do(req)
	if err != nil {
		return nil, fmt.Errorf("nacos request: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(io.LimitReader(resp.Body, 512))
		return nil, fmt.Errorf("nacos returned %s: %s", resp.Status, strings.TrimSpace(string(body)))
	}

	var list nacosInstanceList
	dec := json.NewDecoder(io.LimitReader(resp.Body, 4<<20))
	if err := dec.Decode(&list); err != nil {
		return nil, fmt.Errorf("decode nacos response: %w", err)
	}

	hosts := make([]string, 0, len(list.Hosts))
	for _, h := range list.Hosts {
		if !h.Healthy || !h.Enabled || h.IP == "" || h.Port <= 0 {
			continue
		}
		hosts = append(hosts, net.JoinHostPort(h.IP, strconv.Itoa(h.Port)))
	}
	if len(hosts) == 0 {
		return nil, fmt.Errorf("no healthy instances for service %q", service)
	}
	// Nacos 返回顺序不保证稳定，排序后轮询更均匀。
	sort.Strings(hosts)

	urls := make([]*url.URL, 0, len(hosts))
	for _, h := range hosts {
		urls = append(urls, &url.URL{Scheme: "http", Host: h})
	}
	return urls, nil
}
