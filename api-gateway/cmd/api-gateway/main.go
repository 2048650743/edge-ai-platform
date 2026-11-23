// api-gateway：一个用 Go 标准库写的极简网关。
//
// 它只做四件事：
//  1. 按路由表把请求转发给对应服务（ReverseProxy）
//  2. 用 Nacos 拿到服务实例地址（拿不到就退回写死的地址）
//  3. 处理 CORS 预检
//  4. 剥离客户端伪造的可信头，给 agent 路由注入内部令牌
//
// 没有第三方库。SSE 和 WebSocket 由 httputil.ReverseProxy 原生支持。
package main

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"syscall"
	"time"

	"github.com/fhg/edge-ai-platform/api-gateway/internal/config"
	"github.com/fhg/edge-ai-platform/api-gateway/internal/discovery"
	"github.com/fhg/edge-ai-platform/api-gateway/internal/gateway"
)

// version 由 Dockerfile 的 -ldflags "-X main.version=..." 注入。
var version = "dev"

func main() {
	if len(os.Args) > 1 && (os.Args[1] == "-healthcheck" || os.Args[1] == "--healthcheck") {
		os.Exit(healthcheck())
	}

	logger := slog.New(slog.NewTextHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo}))
	slog.SetDefault(logger)

	cfg := config.Load()
	resolver, err := discovery.New(cfg)
	if err != nil {
		logger.Error("initialize discovery failed", "error", err)
		os.Exit(1)
	}

	addr := net.JoinHostPort(cfg.Addr, strconv.Itoa(cfg.Port))
	srv := &http.Server{
		Addr:              addr,
		Handler:           gateway.NewHandler(cfg, resolver),
		ReadHeaderTimeout: 10 * time.Second,
		IdleTimeout:       120 * time.Second,
		// 不设 WriteTimeout：SSE / WebSocket 长连接需要一直保持。
	}

	logger.Info("api-gateway starting",
		"addr", addr,
		"routes", len(cfg.Routes),
		"discovery", resolver.Describe(),
		"version", version,
	)

	serverErr := make(chan error, 1)
	go func() { serverErr <- srv.ListenAndServe() }()

	stop, cancel := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer cancel()

	select {
	case err := <-serverErr:
		if err != nil && !errors.Is(err, http.ErrServerClosed) {
			logger.Error("server failed", "error", err)
			os.Exit(1)
		}
	case <-stop.Done():
		logger.Info("shutdown signal received")
		ctx, cancelShutdown := context.WithTimeout(context.Background(), 15*time.Second)
		defer cancelShutdown()
		_ = srv.Shutdown(ctx)
	}
}

// healthcheck 供 docker healthcheck 使用，避免镜像里额外安装 curl。
func healthcheck() int {
	port := 8080
	if v := os.Getenv("GATEWAY_PORT"); v != "" {
		if n, err := strconv.Atoi(v); err == nil && n > 0 {
			port = n
		}
	}
	client := &http.Client{Timeout: 3 * time.Second}
	resp, err := client.Get("http://127.0.0.1:" + strconv.Itoa(port) + "/actuator/health")
	if err != nil {
		fmt.Fprintln(os.Stderr, "healthcheck failed:", err)
		return 1
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 4096))
	if resp.StatusCode != http.StatusOK {
		return 1
	}
	return 0
}
