FROM node:22-alpine AS frontend
WORKDIR /frontend
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/index.html frontend/vite.config.js ./
COPY frontend/src src
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml mvnw ./
COPY .mvn .mvn
COPY src src
COPY --from=frontend /frontend/dist src/main/resources/static
RUN chmod +x mvnw && ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:21-jdk-alpine
RUN addgroup -S bulkbridge && adduser -S -G bulkbridge bulkbridge
WORKDIR /app
RUN mkdir /app/storage && chown -R bulkbridge:bulkbridge /app
COPY --from=build --chown=bulkbridge:bulkbridge /build/target/bulkbridge-0.0.1-SNAPSHOT.jar app.jar
USER bulkbridge
ENV JAVA_TOOL_OPTIONS="-Xms128m -Xmx512m"
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=6 CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
