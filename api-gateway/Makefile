APP  := api-gateway
PKG  := ./cmd/api-gateway

.PHONY: build run test vet fmt healthcheck docker clean

## build: 编译静态二进制到 bin/
build:
	CGO_ENABLED=0 go build -trimpath -ldflags="-s -w -X main.version=dev" -o bin/$(APP) $(PKG)

## run: 本地直接运行
run:
	go run $(PKG)

## test: 跑测试（当前没有测试文件，命令仍可用）
test:
	go test ./...

## vet: 静态检查
vet:
	go vet ./...

## fmt: 格式化
fmt:
	gofmt -l -w .

## healthcheck: 检查本机网关健康状态
healthcheck:
	go run $(PKG) -healthcheck

## docker: 构建镜像
docker:
	docker build -t $(APP) .

clean:
	rm -rf bin
