FROM maven:3.9.9-eclipse-temurin-21 AS build
ARG SERVICE_NAME
WORKDIR /app

# 使用阿里云镜像源加速apt
RUN sed -i 's/archive.ubuntu.com/mirrors.aliyun.com/g' /etc/apt/sources.list.d/ubuntu.sources 2>/dev/null || \
    sed -i 's/archive.ubuntu.com/mirrors.aliyun.com/g' /etc/apt/sources.list 2>/dev/null || true

COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .

RUN --mount=type=cache,target=/root/.m2/repository \
    /bin/sh -c 'for i in 1 2 3; do \
      mvn -s /root/.m2/settings.xml -B -ntp -DskipTests \
      -Dmaven.wagon.http.retryHandler.count=5 \
      -Dmaven.wagon.rto=600000 \
      -Dhttps.protocols=TLSv1.2 \
      dependency:go-offline && exit 0; \
      echo "go-offline failed (attempt ${i}/3), retrying..."; \
      sleep 10; \
    done; \
    exit 1'

COPY src ./src

RUN --mount=type=cache,target=/root/.m2/repository \
    /bin/sh -c 'for i in 1 2 3; do \
      mvn -s /root/.m2/settings.xml -B -ntp -DskipTests \
      -Dmaven.wagon.http.retryHandler.count=5 \
      -Dmaven.wagon.rto=600000 \
      -Dhttps.protocols=TLSv1.2 \
      clean package && exit 0; \
      echo "clean package failed (attempt ${i}/3), retrying..."; \
      sleep 10; \
    done; \
    exit 1'

FROM maven:3.9.9-eclipse-temurin-21
ARG SERVICE_NAME
WORKDIR /app
COPY --from=build /app/target/${SERVICE_NAME}-0.0.1-SNAPSHOT.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
