# agent-runner - AGENTS Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)
> Contract: [agent-runner-api](../docs/architecture/agent-runner-api.md), [ADR 0023](../docs/adr/0023-visitor-product-questions.md).

## Rules

- No dependency on an open4goods module, no Nudger secret, no read of `/opt/open4goods/config`.
  The only secrets are the shared token and the provider keys, from the environment.
- Never put the prompt on a command line, and never log the prompt, the schema or the provider output.
- A new provider is an `AgentAdapter` bean. It must not widen the tools of the CLI beyond web
  search, web fetch and the declared MCP servers.
- Never report a figure the CLI did not give as zero: leave it absent.
- Pin CLI versions in `Dockerfile` (`ARG`), never `latest`.

## Layout

`controller` (API), `service` (`RunService`, `ProcessExecutor`), `adapter` (Claude Code, Codex),
`config` (properties, token filter), `dto`. Tests use a shell script as a fake CLI.
