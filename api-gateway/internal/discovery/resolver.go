// Package discovery 解析上游服务地址，优先级：UPSTREAM_* > Nacos > 静态地址。
package discovery

import (
	"encoding/json"
	"fmt"
	"io"
	"math/rand"
	"net"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/fhg/edge-ai-platform/api-gateway/internal/config"
)

// Resolver 从 Nacos 或静态表里挑一个上游实例，结果按 RefreshSec 缓存。
type Resolver struct {
	nacosURL  string
	namespace string
	enabled   bool
	refresh   time.Duration
	client    *http.Client
	overrides map[string]string
	statics   map[string]string

	mu    sync.RWMutex
	cache map[string]cacheEntry
}

type cacheEntry struct {
	addrs []string
	at    time.Time
}

// New 根据配置构建解析器。
func New(cfg *config.Config) (*Resolver, error) {
	r := &Resolver{
		namespace: cfg.NacosNamespace,
		enabled:   cfg.NacosEnabled,
		refresh:   time.Duration(cfg.RefreshSec) * time.Second,
		client:    &http.Client{Timeout: 3 * time.Second},
		overrides: cfg.Upstreams,
		statics:   cfg.Statics,
		cache:     map[string]cacheEntry{},
	}
	if r.refresh <= 0 {
		r.refresh = 5 * time.Second
	}

	if r.enabled {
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
		r.nacosURL = strings.TrimSuffix(u.String(), "/")
	}
	return r, nil
}

// Describe 返回当前使用的发现方式，仅用于启动日志。
func (r *Resolver) Describe() string {
	if r.enabled && r.nacosURL != "" {
		return "nacos"
	}
	return "static"
}

// Pick 返回一个可直接使用的上游地址。多个实例时随机挑一个（简单负载均衡）。
func (r *Resolver) Pick(service string) (*url.URL, error) {
	if raw, ok := r.overrides[service]; ok {
		return normalizeURL(raw)
	}
	addrs, err := r.addrs(service)
	if err != nil {
		return nil, err
	}
	if len(addrs) == 0 {
		return nil, fmt.Errorf("no instances for service %q", service)
	}
	return &url.URL{Scheme: "http", Host: addrs[rand.Intn(len(addrs))]}, nil
}

func (r *Resolver) addrs(service string) ([]string, error) {
	r.mu.RLock()
	entry, ok := r.cache[service]
	r.mu.RUnlock()
	if ok && time.Since(entry.at) < r.refresh {
		return entry.addrs, nil
	}

	addrs, err := r.fetch(service)
	if err != nil {
		if ok {
			return entry.addrs, nil // Nacos 抖动时先用旧结果
		}
		return nil, err
	}

	r.mu.Lock()
	r.cache[service] = cacheEntry{addrs: addrs, at: time.Now()}
	r.mu.Unlock()
	return addrs, nil
}

func (r *Resolver) fetch(service string) ([]string, error) {
	if !r.enabled {
		if addrs, ok := r.staticAddrs(service); ok {
			return addrs, nil
		}
		return nil, fmt.Errorf("no static upstream for service %q", service)
	}

	addrs, err := r.fetchNacos(service)
	if err == nil && len(addrs) > 0 {
		return addrs, nil
	}
	// Nacos 报错或没有健康实例时，退回静态地址。
	if static, ok := r.staticAddrs(service); ok {
		return static, nil
	}
	if err != nil {
		return nil, err
	}
	return nil, fmt.Errorf("no healthy instances for service %q", service)
}

func (r *Resolver) staticAddrs(service string) ([]string, bool) {
	raw, ok := r.statics[service]
	if !ok {
		return nil, false
	}
	u, err := normalizeURL(raw)
	if err != nil {
		return nil, false
	}
	return []string{u.Host}, true
}

func (r *Resolver) fetchNacos(service string) ([]string, error) {
	q := url.Values{}
	q.Set("serviceName", service)
	q.Set("healthyOnly", "true")
	if r.namespace != "" {
		q.Set("namespaceId", r.namespace)
	}

	resp, err := r.client.Get(r.nacosURL + "/nacos/v1/ns/instance/list?" + q.Encode())
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("nacos returned %s", resp.Status)
	}

	var list struct {
		Hosts []struct {
			IP      string `json:"ip"`
			Port    int    `json:"port"`
			Healthy bool   `json:"healthy"`
			Enabled bool   `json:"enabled"`
		} `json:"hosts"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(&list); err != nil {
		return nil, err
	}

	addrs := make([]string, 0, len(list.Hosts))
	for _, h := range list.Hosts {
		if h.Healthy && h.Enabled && h.IP != "" && h.Port > 0 {
			addrs = append(addrs, net.JoinHostPort(h.IP, strconv.Itoa(h.Port)))
		}
	}
	return addrs, nil
}

// normalizeURL 允许写 127.0.0.1:8080 这种不带 scheme 的地址。
func normalizeURL(raw string) (*url.URL, error) {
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
	if u.Host == "" {
		return nil, fmt.Errorf("missing host in %q", raw)
	}
	return u, nil
}
