FROM eclipse-temurin:21-jdk-jammy AS builder
WORKDIR /workspace

ENV ORG_GRADLE_OPTS="-Xmx384m -XX:MaxMetaspaceSize=256m -Dorg.gradle.daemon=false"

COPY server/gradlew server/build.gradle.kts server/settings.gradle.kts ./server/
COPY server/gradle ./server/gradle

RUN chmod +x ./server/gradlew \
    && cd /workspace/server \
    && ./gradlew --no-daemon help

COPY proto ./proto
COPY server/src ./server/src

RUN cd /workspace/server \
    && ./gradlew --no-daemon --max-workers=1 bootJar -x test

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S syncmate && adduser -S -G syncmate syncmate \
    && mkdir -p /app/logs \
    && chown -R syncmate:syncmate /app

COPY --from=builder /workspace/server/build/libs/syncmate-server-0.0.1-SNAPSHOT.jar /app/app.jar
RUN chown syncmate:syncmate /app/app.jar

USER syncmate

EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-Xms96m -Xmx320m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m -Xss256k -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
