# Agent runner image (ADR 0023). Build context: the repository root.
#   docker build -f agent-runner/Dockerfile -t open4goods/agent-runner .
FROM maven:3.10-eclipse-temurin-21@sha256:f730a52ec8fe6a7d1de467e7e06f5dc002691ef6c631ef6b7fb166f56b6e1ba2 AS build
WORKDIR /src
COPY pom.xml .
COPY agent-runner/pom.xml agent-runner/pom.xml
# Only the agent-runner module is built: it depends on no other module of the reactor.
COPY agent-runner/src agent-runner/src
RUN mvn --batch-mode -q -f agent-runner/pom.xml -DskipTests package \
 && cp agent-runner/target/agent-runner-0.0.1-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b
ARG CLAUDE_CODE_VERSION=2.1.332
ARG CODEX_VERSION=0.172.0
# Node and the two CLIs, versions pinned: a bump is a reviewed change of these two ARG lines.
RUN apt-get update \
 && apt-get install -y --no-install-recommends nodejs npm ca-certificates \
 && npm install -g --no-fund --no-audit \
      "@anthropic-ai/claude-code@${CLAUDE_CODE_VERSION}" "@openai/codex@${CODEX_VERSION}" \
 && rm -rf /var/lib/apt/lists/* /root/.npm
RUN useradd --system --uid 10001 --create-home --home-dir /home/runner runner \
 && mkdir -p /var/lib/agent-runner && chown runner /var/lib/agent-runner
COPY --from=build /app.jar /opt/agent-runner/app.jar
USER runner
ENV RUNNER_WORK_ROOT=/var/lib/agent-runner SERVER_PORT=8095
EXPOSE 8095
ENTRYPOINT ["java", "-jar", "/opt/agent-runner/app.jar"]
