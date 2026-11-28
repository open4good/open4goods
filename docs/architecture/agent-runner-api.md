# Agent runner API

Contract of the `agent-runner` module (ADR 0023, sections 2 and 5). The runner executes one agent
CLI run at a time per slot and returns its output. It holds provider keys and no Nudger secret: it
reads no file of `/opt/open4goods/config`, no Elasticsearch, SMTP or API-key setting.

## Why a container

`api` does not start the CLI as a subprocess. Its Unix user reads the Nudger secrets, and each
release restarts `nudger-jvm@api` and kills its child processes. The runner is a separate container
whose runs survive a release of `api`.

## Authentication

Every request but `GET /actuator/health` carries `Authorization: Bearer <RUNNER_TOKEN>`. A missing
or wrong token gets 401. An empty configured token rejects everything.

## `POST /runs`

Body (JSON):

| Field | Type | Notes |
|---|---|---|
| `runType` | string | Caller label, `[a-z0-9-]{1,40}`, for example `grill` or `article`. Logged only. |
| `provider` | `claude-code` or `codex` | CLI to drive. |
| `model` | string, optional | Passed to the CLI, provider default when absent. |
| `prompt` | string | At most 200,000 characters. Sent on standard input, never on the command line. |
| `jsonSchema` | object | Schema of the final answer. |
| `mcpServers` | map name to `{url, headers?}`, optional | Streamable HTTP servers, http(s) URLs only. |
| `maxBudgetUsd` | decimal 0.01 to 50, optional | Enforced by Claude Code only. |
| `maxTurns` | int 1 to 200, optional | Claude Code only, default 20. |
| `timeoutSeconds` | int, optional | Wall-clock, capped by `runner.max-timeout` (15 min), default 5 min. |

Answers: `202 {"runId": "..."}`, `400` invalid body (no value echoed), `401`, `429` queue full.

## `GET /runs/{id}`

```json
{
  "runId": "...",
  "status": "QUEUED | RUNNING | SUCCEEDED | FAILED | TIMED_OUT",
  "result": {},
  "usage": {},
  "costUsd": 0.42,
  "error": "...",
  "createdAt": "...",
  "finishedAt": "..."
}
```

Absent fields are omitted. `result` is set only for `SUCCEEDED`. `costUsd` is the cost reported by
the CLI: Claude Code gives `total_cost_usd`, Codex gives none, so the field is absent (never 0) and
the caller estimates from `usage`. `error` never holds the prompt or raw provider output.

A finished run stays readable 24 h (`runner.result-ttl`), then answers 404. State is in memory: after
a restart of the runner, a known run id answers 404 and `api` resubmits the run. `api` stores the run
id and resumes polling it after its own restart instead of starting a new run.

## Adapters

One interface (`AgentAdapter`), two implementations. Each builds the command and reads the output;
`ProcessExecutor` starts the process, so isolation is the same for both.

| | Claude Code | Codex |
|---|---|---|
| Command | `claude -p --bare --tools "WebSearch,WebFetch" --allowedTools "mcp__<name>__*" --permission-mode dontAsk --mcp-config <file> --strict-mcp-config --json-schema <schema> --output-format json --max-turns N [--max-budget-usd X]` | `codex exec --json --output-schema <file> -o <file> --ephemeral --skip-git-repo-check --ignore-user-config --ignore-rules --sandbox read-only -c features.shell_tool=false -c approval_policy="never" -c web_search="live" -c mcp_servers.<name>.url=...` |
| Result | `structured_output` | the `-o` file |
| Cost | `total_cost_usd` | none |
| Fails when | `is_error`, non-zero exit, `mcp_server_errors` not empty, `structured_output` absent | `turn.failed` or `error` event, non-zero exit, `-o` file empty or not a JSON object |
| Credential | `ANTHROPIC_API_KEY` | `CODEX_API_KEY` |

Codex `web_search="live"` in `exec` mode is not confirmed by the Codex documentation. Check it against
the pinned version before enabling Codex for public traffic. Codex has no budget or turn limit in
`exec` mode: the wall-clock timeout is its only bound. A failing MCP tool call is not detected for
Codex.

## Isolation

- Fresh `HOME` and working directory per run, deleted when the run ends.
- Empty environment: `PATH`, `HOME`, `LANG` and the provider key of that run only.
- No shell or file tool: Claude `--tools` lists web tools only, Codex runs with `features.shell_tool=false` and a read-only sandbox.
- Wall-clock timeout, then the process and its descendants are killed.
- Non-root user in the image (uid 10001). CLI versions are pinned by `ARG` in `agent-runner/Dockerfile`.
- Egress: public HTTPS (and DNS) plus `mcp-server`'s internal listener, nothing else (see Deployment).

## Configuration

`RUNNER_TOKEN`, `RUNNER_CONCURRENCY` (default 2), `ANTHROPIC_API_KEY`, `CODEX_API_KEY`,
`RUNNER_WORK_ROOT`, `SERVER_PORT` (default 8095).

## Deployment (beta, GOU-2816)

- Compose service: open4goods-config `docker-compose/beta/docker-compose.agent-runner.yml`, started by
  `publish-agent-runner.sh beta`. Read-only root filesystem, tmpfs work root and home, no capability.
- API: `http://127.0.0.1:8096` on the host, for `api` only.
- Network: `agent_runner_network`, `172.31.239.0/24`, gateway `172.31.239.1`, bridge `br-agentrunner`.
  open4good/fleet F31 lets it reach `172.31.239.1:8095` (the internal listener of `mcp-server`, the
  `mcpServers` URL `api` sends: `http://172.31.239.1:8095/mcp`) and public HTTPS; Elasticsearch, other
  host ports and other containers are dropped. The publish script refuses to start without those rules.
- Secrets (GitHub Environment `beta`, `render-service-secrets.sh`, service `agent-runner`):
  `AGENT_RUNNER_TOKEN` → `RUNNER_TOKEN`, `AGENT_RUNNER_ANTHROPIC_API_KEY` → `ANTHROPIC_API_KEY`,
  `AGENT_RUNNER_CODEX_API_KEY` → `CODEX_API_KEY`. `AGENT_RUNNER_TOKEN` is coupled with `api`, which sends it.
- Image: built and loaded on the host by `agentRunnerBeta.yml` (`mode=apply` from `main`), no registry;
  each load also keeps the `open4goods/agent-runner:<sha>` tag for a rollback.
