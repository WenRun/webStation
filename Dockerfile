# syntax=docker/dockerfile:1
# 只在构建阶段使用 Node.js，产出 Vue 静态文件。
FROM node:24-bookworm-slim AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# 将前端资源和 Spring Boot 后端打成同一个可执行 JAR。
FROM eclipse-temurin:21-jdk-jammy AS backend
WORKDIR /build/backend
COPY backend/.mvn/ ./.mvn/
COPY backend/mvnw backend/pom.xml ./
COPY backend/src/main/ ./src/main/
COPY --from=frontend /build/frontend/dist/ /build/frontend/dist/
RUN ./mvnw -B -ntp -DskipTests package

# 运行阶段只保留 JRE，以非 root 用户使用持久化卷。
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
RUN mkdir -p /data && chown 10001:10001 /data
COPY --from=backend /build/backend/target/webstation.jar /app/webstation.jar
# 容器内监听所有接口，宿主机绑定范围仍由 Compose 的端口配置决定。
ENV SPRING_PROFILES_ACTIVE=prod SERVER_ADDRESS=0.0.0.0
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/webstation.jar"]
