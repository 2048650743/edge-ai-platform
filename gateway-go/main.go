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
	"runtime"
	"strconv"
	"strings"
	"syscall"
	"time"

	"github.com/go-kratos/gateway/client"
	"github.com/go-kratos/gateway/middleware"
	_ "github.com/go-kratos/gateway/middleware/cors"
	_ "github.com/go-kratos/gateway/middleware/logging"
	"github.com/go-kratos/gateway/proxy"
)

// version 由 Dockerfile 的 -ldflags "-X main.version=..." 注入。
var version = "dev"

func main() {
	if len(os.Args) > 1 {
		switch os.Args[1] {
		case "-healthcheck", "--healthcheck":
			os.Exit(healthcheck())
		case "-version", "--version", "version":
			fmt.Printf("api-gateway (go-kratos-gateway) %s %s\n", version, runtime.Version())
			return
		}
	}

	logger := slog.New(slog.NewTextHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo}))
	slog.SetDefault(logger)

	cfg, err := loadConfig()
	if err != nil {
		logger.Error("load config failed", "error", err)
		os.Exit(1)
	}
	configureTrusted(cfg.Trusted)
	if cfg.Trusted.InternalTokenEnv != "" && strings.TrimSpace(os.Getenv(cfg.Trusted.InternalTokenEnv)) == "" {
		logger.Warn("internal token is empty; agent routes will be rejected downstream",
			"env", cfg.Trusted.InternalTokenEnv)
	}

	discovery, err := newServiceDiscovery(cfg, logger)
	if err != nil {
		logger.Error("initialize discovery failed", "error", err)
		os.Exit(1)
	}

	clientFactory := client.NewFactory(discovery)
	gw, err := proxy.New(clientFactory, middleware.Create)
	if err != nil {
		logger.Error("initialize gateway failed", "error", err)
		os.Exit(1)
	}

	gwCfg, err := buildGatewayConfig(cfg)
	if err != nil {
		logger.Error("build gateway config failed", "error", err)
		os.Exit(1)
	}
	if err := gw.Update(client.NewBuildContext(gwCfg), gwCfg); err != nil {
		logger.Error("apply gateway config failed", "error", err)
		os.Exit(1)
	}

	addr := net.JoinHostPort(cfg.Server.Addr, strconv.Itoa(cfg.Server.Port))
	srv := &http.Server{
		Addr:              addr,
		Handler:           newOuterGateway(gw, cfg, discovery, logger),
		ReadHeaderTimeout: time.Duration(cfg.Server.ReadHeaderTimeoutSec) * time.Second,
		IdleTimeout:       time.Duration(cfg.Server.IdleTimeoutSec) * time.Second,
		// 不设 WriteTimeout：SSE 流式诊断和 WebSocket 长连接需要一直保持。
	}

	logger.Info("api-gateway starting",
		"addr", addr,
		"routes", len(cfg.Routes),
		"endpoints", len(gwCfg.Endpoints),
		"discovery", discovery.Describe(),
		"cors_origins", cfg.CORS.AllowedOriginPatterns,
		"version", version,
	)

	serverErr := make(chan error, 1)
	go func() {
		serverErr <- srv.ListenAndServe()
	}()

	stop, cancel := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer cancel()

	select {
	case err := <-serverErr:
		if err != nil && !errors.Is(err, http.ErrServerClosed) {
			logger.Error("server failed", "error", err)
			os.Exit(1)
		}
	case <-stop.Done():
		logger.Info("shutdown signal received, draining connections")
		ctx, cancelShutdown := context.WithTimeout(context.Background(),
			time.Duration(cfg.Server.ShutdownTimeoutSec)*time.Second)
		defer cancelShutdown()
		if err := srv.Shutdown(ctx); err != nil {
			logger.Error("graceful shutdown failed, forcing close", "error", err)
			_ = srv.Close()
		}
		logger.Info("api-gateway stopped")
	}
}

// healthcheck 供 docker healthcheck 使用，避免镜像里额外安装 curl/wget。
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
		fmt.Fprintln(os.Stderr, "healthcheck status:", resp.StatusCode)
		return 1
	}
	return 0
}

func runtimeVersion() string { return runtime.Version() }
