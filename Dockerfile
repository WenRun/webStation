# 默认使用 Docker 官方镜像；部署环境也可传入同一官方镜像的可信镜像源或摘要。
ARG NODE_IMAGE=node:24-bookworm-slim
ARG JAVA_BUILD_IMAGE=eclipse-temurin:21-jdk-jammy
ARG JAVA_RUNTIME_IMAGE=eclipse-temurin:21-jre-jammy

# 只在构建阶段使用 Node.js，产出 Vue 静态文件。
FROM ${NODE_IMAGE} AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# 将前端资源和 Spring Boot 后端打成同一个可执行 JAR。
FROM ${JAVA_BUILD_IMAGE} AS backend
WORKDIR /build/backend
COPY backend/.mvn/ ./.mvn/
COPY backend/mvnw backend/pom.xml ./
COPY backend/src/main/ ./src/main/
COPY --from=frontend /build/frontend/dist/ /build/frontend/dist/
RUN ./mvnw -B -ntp -DskipTests package

# 运行阶段只保留 JRE，以非 root 用户使用持久化卷。
FROM ${JAVA_RUNTIME_IMAGE}
WORKDIR /app
RUN mkdir -p /data && chown 10001:10001 /data
COPY --from=backend /build/backend/target/webstation.jar /app/webstation.jar
# 容器内监听所有接口，宿主机绑定范围仍由 Compose 的端口配置决定。
ENV SPRING_PROFILES_ACTIVE=prod SERVER_ADDRESS=0.0.0.0
USER 10001:10001
EXPOSE 8080
# 用现有 Bash 发出 HTTP 探针，单独暴露就绪状态，不往运行镜像加 curl 或监控代理。
HEALTHCHECK --interval=30s --timeout=8s --start-period=45s --retries=3 \
  CMD ["bash", "-ec", "exec 3<>/dev/tcp/127.0.0.1/${SERVER_PORT:-8080}; printf 'GET /readyz HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3; read -r http status rest <&3; test \"$status\" = 200"]
ENTRYPOINT ["java", "-jar", "/app/webstation.jar"]
