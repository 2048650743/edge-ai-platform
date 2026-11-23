# syntax=docker/dockerfile:1

# 构建阶段：Go 静态编译，产物不依赖 libc
FROM golang:1.24-alpine AS build
WORKDIR /src
ARG VERSION=dev
# 默认走国内代理；海外构建机可 --build-arg GOPROXY=https://proxy.golang.org,direct
ARG GOPROXY=https://goproxy.cn,direct
ENV GOPROXY=${GOPROXY}
RUN apk add --no-cache ca-certificates
COPY go.mod go.sum ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath \
      -ldflags="-s -w -X main.version=${VERSION}" \
      -o /out/gateway .

# 运行阶段：scratch + 单个二进制，镜像约 8MB
FROM scratch
COPY --from=build /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-certificates.crt
COPY --from=build /out/gateway /gateway
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["/gateway"]
