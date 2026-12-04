# Builds the web app and the server into one image. Build from the repository root: docker build -t credvane .

# 1. Web app (Vite, pnpm). Gradle ships web/dist inside the jar.
FROM node:26-slim AS web
RUN npm install -g pnpm@12
WORKDIR /build/web
COPY web/package.json web/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY web/ ./
RUN pnpm build

# 2. Server jar, with the built web app copied in so Gradle does not need Node.
FROM eclipse-temurin:25-jdk AS server
# The version the app shows: the release workflow passes the tag (without "v") or main-<commit>.
ARG CREDVANE_VERSION=dev
WORKDIR /build/server
COPY server/gradlew ./
COPY server/gradle ./gradle
COPY server/settings.gradle server/build.gradle server/gradle.properties ./
RUN ./gradlew --no-daemon -PskipFrontend dependencies > /dev/null
COPY server/ ./
COPY --from=web /build/web/dist ../web/dist
RUN ./gradlew --no-daemon -PskipFrontend -PcredvaneVersion="$CREDVANE_VERSION" shadowJar -x test \
 && cp build/libs/*-all.jar /credvane.jar

# 3. Runtime
FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 credvane
COPY --from=server /credvane.jar /app/credvane.jar
USER credvane
EXPOSE 9091
ENTRYPOINT ["java", "-jar", "/app/credvane.jar"]
