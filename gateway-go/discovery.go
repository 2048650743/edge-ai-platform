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

	"github.com/go-kratos/kratos/v2/registry"
)

// serviceDiscovery 把 Nacos 的实例列表适配成网关库需要的 registry.Discovery。
// 网关库只依赖 kratos 的 registry 接口，Nacos 细节全部收在这里。
//
// 优先级：UPSTREAM_* 环境变量 > Nacos > staticUpstreams 兜底。
type serviceDiscovery struct {
	cfg       DiscoveryConfig
	base      string
	namespace string
	refresh   time.Duration
	client    *http.Client
	log       *slog.Logger
	static    map[string]string
	overrides map[string]string
}

func newServiceDiscovery(cfg *Config, logger *slog.Logger) (*serviceDiscovery, error) {
	d := &serviceDiscovery{
		cfg:       cfg.Discovery,
		namespace: strings.TrimSpace(cfg.Discovery.Namespace),
		refresh:   time.Duration(cfg.Discovery.RefreshSec) * time.Second,
		client:    &http.Client{Timeout: 3 * time.Second},
		log:       logger,
		static:    cfg.Upstreams,
	}
	if d.refresh <= 0 {
		d.refresh = 5 * time.Second
	}

	if cfg.Discovery.Enabled {
		base := strings.TrimSpace(cfg.Discovery.NacosAddr)
		if base == "" {
			return nil, fmt.Errorf("nacos address is empty")
		}
		if !strings.Contains(base, "://") {
			base = "http://" + base
		}
		u, err := url.Parse(base)
		if err != nil || u.Host == "" {
			return nil, fmt.Errorf("invalid nacos address %q", cfg.Discovery.NacosAddr)
		}
		d.base = strings.TrimSuffix(u.String(), "/")
	}

	overrides, err := upstreamOverridesFromEnv()
	if err != nil {
		return nil, err
	}
	d.overrides = overrides
	return d, nil
}

func (d *serviceDiscovery) Describe() string {
	if d.cfg.Enabled && d.base != "" {
		return "nacos"
	}
	return "static"
}

func (d *serviceDiscovery) GetService(ctx context.Context, serviceName string) ([]*registry.ServiceInstance, error) {
	instances, err := d.fetch(ctx, serviceName)
	if err == nil {
		return instances, nil
	}
	if fallback, ok := d.staticInstances(serviceName); ok {
		return fallback, nil
	}
	return nil, err
}

func (d *serviceDiscovery) Watch(ctx context.Context, serviceName string) (registry.Watcher, error) {
	return newServiceWatcher(ctx, d, serviceName), nil
}

func (d *serviceDiscovery) fetch(ctx context.Context, service string) ([]*registry.ServiceInstance, error) {
	if raw, ok := d.overrides[service]; ok {
		return d.instancesFromURL(raw, service)
	}
	if !d.cfg.Enabled || d.base == "" {
		if fallback, ok := d.staticInstances(service); ok {
			return fallback, nil
		}
		return nil, fmt.Errorf("no static upstream for service %q", service)
	}

	urls, err := d.fetchNacos(ctx, service)
	if err != nil {
		return nil, err
	}
	return urls, nil
}

func (d *serviceDiscovery) staticInstances(service string) ([]*registry.ServiceInstance, bool) {
	raw, ok := d.static[service]
	if !ok || strings.TrimSpace(raw) == "" {
		return nil, false
	}
	instances, err := d.instancesFromURL(raw, service)
	if err != nil {
		return nil, false
	}
	return instances, true
}

func (d *serviceDiscovery) instancesFromURL(raw, service string) ([]*registry.ServiceInstance, error) {
	u, err := parseTargetURL(raw)
	if err != nil {
		return nil, err
	}
	endpoint := u.Scheme + "://" + u.Host
	return []*registry.ServiceInstance{{
		ID:        service + "-static",
		Name:      service,
		Version:   "v1",
		Metadata:  map[string]string{"weight": "10"},
		Endpoints: []string{endpoint},
	}}, nil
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

func (d *serviceDiscovery) fetchNacos(ctx context.Context, service string) ([]*registry.ServiceInstance, error) {
	q := url.Values{}
	q.Set("serviceName", service)
	q.Set("healthyOnly", "true")
	if d.namespace != "" {
		q.Set("namespaceId", d.namespace)
	}
	endpoint := d.base + "/nacos/v1/ns/instance/list?" + q.Encode()

	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, err
	}
	resp, err := d.client.Do(req)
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
	// Nacos 返回顺序不保证稳定，排序后再计算 hash，避免无意义更新。
	sort.Strings(hosts)

	instances := make([]*registry.ServiceInstance, 0, len(hosts))
	for _, host := range hosts {
		instances = append(instances, &registry.ServiceInstance{
			ID:        service + "-" + host,
			Name:      service,
			Version:   "v1",
			Metadata:  map[string]string{"weight": "10"},
			Endpoints: []string{"http://" + host},
		})
	}
	return instances, nil
}

// serviceWatcher 用轮询实现 kratos 的 registry.Watcher。
// Nacos v1 OpenAPI 没有长连接推送（除非引入 gRPC SDK），但网关只需要秒级感知，
// 轮询 5 秒足够，而且不增加第三方依赖。
type serviceWatcher struct {
	discovery *serviceDiscovery
	service   string
	ctx       context.Context
	cancel    context.CancelFunc
	ch        chan []*registry.ServiceInstance
	last      string
	once      sync.Once
}

func newServiceWatcher(parent context.Context, d *serviceDiscovery, service string) *serviceWatcher {
	ctx, cancel := context.WithCancel(parent)
	w := &serviceWatcher{
		discovery: d,
		service:   service,
		ctx:       ctx,
		cancel:    cancel,
		ch:        make(chan []*registry.ServiceInstance, 1),
	}
	go w.run()
	return w
}

func (w *serviceWatcher) run() {
	timer := time.NewTimer(0)
	defer timer.Stop()
	for {
		select {
		case <-w.ctx.Done():
			return
		case <-timer.C:
		}

		instances, err := w.discovery.fetch(w.ctx, w.service)
		if err != nil {
			w.discovery.log.Warn("service discovery refresh failed",
				"service", w.service, "error", err)
			if fallback, ok := w.discovery.staticInstances(w.service); ok {
				instances = fallback
			} else {
				instances = nil
			}
		}

		hash := instancesHash(instances)
		if hash != w.last {
			w.last = hash
			select {
			case w.ch <- instances:
			case <-w.ctx.Done():
				return
			}
		}
		timer.Reset(w.discovery.refresh)
	}
}

func (w *serviceWatcher) Next() ([]*registry.ServiceInstance, error) {
	select {
	case instances := <-w.ch:
		return instances, nil
	case <-w.ctx.Done():
		return nil, w.ctx.Err()
	}
}

func (w *serviceWatcher) Stop() error {
	w.once.Do(w.cancel)
	return nil
}

func instancesHash(instances []*registry.ServiceInstance) string {
	if len(instances) == 0 {
		return "empty"
	}
	sorted := append([]*registry.ServiceInstance(nil), instances...)
	sort.Slice(sorted, func(i, j int) bool { return sorted[i].ID < sorted[j].ID })
	data, err := json.Marshal(sorted)
	if err != nil {
		return ""
	}
	return string(data)
}
