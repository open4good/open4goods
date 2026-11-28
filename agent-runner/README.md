# agent-runner

Executes agent CLI runs (Claude Code, Codex) behind an asynchronous API. See
[the API contract](../docs/architecture/agent-runner-api.md).

```bash
mvn --offline -pl agent-runner test
docker build -f agent-runner/Dockerfile -t open4goods/agent-runner .
```
