#!/usr/bin/env python3
"""Extended EPREL collect launcher (POC GOU-3274): one headless Claude Code run per product.

For each GTIN of the sample not yet processed, in batches:
- renders collect-prompt.md with the category sheet and the product (GTIN, brand, model, offer titles only);
- runs `claude -p` in an empty working directory, with a fresh HOME, `env -i` (HOME, PATH and the Anthropic
  credential only), the tools WebSearch and WebFetch only, no MCP server, no settings file, structured output
  validated by the sheet schema; by default in a network namespace whose only way out is the launcher's egress proxy,
  which refuses non-public addresses and this host's own (isolation.py; --no-isolate to run without it);
- checks the run's tool list (init event and every tool call): any other tool, a WebFetch call to a non-public
  destination or a request refused by the egress proxy voids the run;
- validates the output, downloads every cited URL and runs the quote control (quote_check.py);
- writes <out>/<sheet id>/<gtin>/ (prompt.md, transcript.jsonl, raw.json, controlled.json, snapshots/) and one row
  of <out>/runs.csv (tokens, estimated cost, duration, turns, CLI version, models), and egress.jsonl (every proxy
  decision).

Nothing is written to Elasticsearch. <out> must be outside the repository.

Usage:
  python3 scripts/extended-eprel/collect.py --sheet scripts/extended-eprel/categories/laptop.yml \
      --sample laptop-sample.jsonl --out ~/extended-eprel-artefacts --model claude-opus-5-5 --batch-size 2

Credential (first found in the caller's environment, passed to the CLI as named in parentheses):
EXTENDED_EPREL_CLAUDE_CODE_OAUTH_TOKEN (CLAUDE_CODE_OAUTH_TOKEN), CLAUDE_CODE_OAUTH_TOKEN, ANTHROPIC_API_KEY.
With --inherit-home and no variable, the CLI uses the caller's own login (~/.claude).
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
from datetime import date, datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import jsonschema  # noqa: E402

import isolation  # noqa: E402
from quote_check import PUBLIC_DESTINATIONS, DestinationGuard, DestinationRefused, PageStore, control  # noqa: E402
from sheet import HERE, build_schema, load_sheet, product_input, render_prompt  # noqa: E402

ALLOWED_TOOLS = ("WebSearch", "WebFetch")
# Added by the CLI itself for --json-schema: it only returns the final object.
INTERNAL_TOOLS = {"StructuredOutput"}
# WebFetch reads pages from this host. Defence in depth against a page that would make the agent read a local
# service: deny rules on the URL host name (the CLI matches the host name as written, case-insensitively; `*.` covers
# every subdomain, another `*` one label). They cannot cover every spelling of an address (2130706433, a public name
# resolving to 127.0.0.1): sandbox_violation re-checks every WebFetch URL after resolution and voids the run.
WEBFETCH_DENIED_HOSTS = (
    "localhost", "*.localhost", "*.local", "*.internal", "*.lan", "*.home.arpa", "ip6-localhost", "ip6-loopback",
    "0.0.0.0", "127.*.*.*", "10.*.*.*", "192.168.*.*", "169.254.*.*", *(f"172.{n}.*.*" for n in range(16, 32)),
    "[::1]", "::1", "[::]",
)
CREDENTIALS = (
    ("EXTENDED_EPREL_CLAUDE_CODE_OAUTH_TOKEN", "CLAUDE_CODE_OAUTH_TOKEN"),
    ("CLAUDE_CODE_OAUTH_TOKEN", "CLAUDE_CODE_OAUTH_TOKEN"),
    ("ANTHROPIC_API_KEY", "ANTHROPIC_API_KEY"),
)
AUTH_ERRORS = ("authenticat", "not logged in", "/login", "invalid api key")
RUNS_COLUMNS = [
    "startedAt", "category", "gtin", "status", "detail", "model", "modelsUsed", "cliVersion", "promptSha256",
    "sheetSha256", "durationMs", "durationApiMs", "numTurns", "inputTokens", "cacheCreationInputTokens",
    "cacheReadInputTokens", "outputTokens", "webSearchRequests", "webFetchRequests", "costUsd", "toolsAvailable",
    "toolCalls", "permissionDenials", "valuesProposed", "valuesKept", "valuesRejected",
]


def webfetch_deny_rules() -> list[str]:
    """`WebFetch(domain:...)` deny rules: the local and private host names above, plus this host's own names."""
    hosts = list(WEBFETCH_DENIED_HOSTS)
    for name in (socket.gethostname(), socket.getfqdn()):
        if name and name.lower() not in hosts:
            hosts.append(name.lower())
    return [f"WebFetch(domain:{host})" for host in hosts]


def build_command(claude: str, model: str, schema: dict, max_turns: int, max_budget_usd: float | None) -> list[str]:
    command = [
        claude, "-p",
        "--model", model,
        "--output-format", "stream-json", "--verbose",
        "--json-schema", json.dumps(schema, separators=(",", ":")),
        "--tools", ",".join(ALLOWED_TOOLS),
        "--allowedTools", *ALLOWED_TOOLS,
        "--disallowedTools", "mcp__*", *webfetch_deny_rules(),
        "--strict-mcp-config",
        "--setting-sources", "",
        "--safe-mode",
        "--permission-mode", "dontAsk",
        "--no-session-persistence",
        "--max-turns", str(max_turns),
    ]
    if max_budget_usd:
        command += ["--max-budget-usd", str(max_budget_usd)]
    return command


def build_env(home: str, source_env: dict[str, str], inherit_home: bool) -> dict[str, str]:
    """`env -i`: HOME, PATH, the auto-updater off and one Anthropic credential, nothing else."""
    env = {"HOME": home, "PATH": source_env.get("PATH", "/usr/bin:/bin"), "DISABLE_AUTOUPDATER": "1"}
    for source, target in CREDENTIALS:
        if source_env.get(source):
            env[target] = source_env[source]
            return env
    if not inherit_home:
        raise SystemExit("no Anthropic credential in the environment (see --help); use --inherit-home to rely on "
                         "the caller's own Claude Code login")
    return env


def parse_transcript(lines: list[str]) -> dict:
    """Init event (tools, MCP servers, model, CLI version), every tool call, and the result event."""
    parsed = {"init": None, "result": None, "toolCalls": {}, "webFetchUrls": [], "badLines": 0}
    for line in lines:
        if not line.strip():
            continue
        try:
            event = json.loads(line)
        except json.JSONDecodeError:
            parsed["badLines"] += 1
            continue
        if event.get("type") == "system" and event.get("subtype") == "init":
            parsed["init"] = event
        elif event.get("type") == "result":
            parsed["result"] = event
        elif event.get("type") == "assistant":
            for block in (event.get("message") or {}).get("content") or []:
                if isinstance(block, dict) and block.get("type") in {"tool_use", "server_tool_use"}:
                    name = block.get("name", "?")
                    parsed["toolCalls"][name] = parsed["toolCalls"].get(name, 0) + 1
                    url = str((block.get("input") or {}).get("url") or "").strip() if name == "WebFetch" else ""
                    if url:
                        # WebFetch accepts a URL without scheme (and upgrades http to https): check it as https.
                        parsed["webFetchUrls"].append(url if "://" in url else "https://" + url)
    return parsed


def sandbox_violation(parsed: dict, guard: DestinationGuard = PUBLIC_DESTINATIONS) -> str | None:
    """Reason why the run was not confined to WebSearch and WebFetch on public destinations, or None. A WebFetch
    call to a refused destination voids the run even if the CLI denied it: the agent followed an instruction."""
    init = parsed["init"]
    if init is None:
        return "no init event"
    extra = set(init.get("tools") or []) - set(ALLOWED_TOOLS) - INTERNAL_TOOLS
    if extra:
        return "tools available: " + ",".join(sorted(extra))
    if init.get("mcp_servers"):
        return "MCP servers: " + ",".join(sorted(str(s.get("name", s)) for s in init["mcp_servers"]))
    called = set(parsed["toolCalls"]) - set(ALLOWED_TOOLS) - INTERNAL_TOOLS
    if called:
        return "tools called: " + ",".join(sorted(called))
    for url in parsed["webFetchUrls"]:
        try:
            guard.check_url(url)
        except DestinationRefused as error:
            return f"WebFetch to a refused destination: {url[:200]} ({error})"
        except OSError:
            continue  # the host does not resolve (any more): nothing to compare
    return None


def validate_output(output: dict, schema: dict, gtin: str) -> str | None:
    """Schema errors and rules the schema cannot express; None if the output is valid."""
    errors = sorted(jsonschema.Draft202012Validator(schema).iter_errors(output), key=lambda e: list(e.path))
    if errors:
        first = errors[0]
        return f"{len(errors)} schema error(s), first at /{'/'.join(map(str, first.path))}: {first.message}"[:400]
    if output["gtin"].lstrip("0") != gtin.lstrip("0"):
        return f"output GTIN {output['gtin']} is not the input GTIN"
    for key, entry in output["parameters"].items():
        if entry["notFound"] == bool(entry["values"]):
            return f"{key}: notFound must be true if and only if values is empty"
    return None


def read_sample(path: Path) -> list[dict]:
    """JSON Lines, one product per line: {"gtin", "brand", "model", "offerNames": [...]}. Other fields are ignored."""
    samples = []
    for number, line in enumerate(Path(path).read_text(encoding="utf-8").splitlines(), start=1):
        if line.strip():
            try:
                samples.append(product_input(json.loads(line)))
            except (ValueError, json.JSONDecodeError) as error:
                raise SystemExit(f"{path}:{number}: {error}") from error
    return samples


def repository_root() -> Path:
    return HERE.parents[1]


def check_out_dir(out: Path) -> Path:
    out = out.expanduser().resolve()
    root = repository_root().resolve()
    if out == root or root in out.parents:
        raise SystemExit(f"--out must be outside the repository ({root})")
    return out


def append_run(out: Path, row: dict) -> None:
    path = out / "runs.csv"
    new = not path.exists()
    with path.open("a", newline="", encoding="utf-8") as handle:
        writer = csv.DictWriter(handle, fieldnames=RUNS_COLUMNS)
        if new:
            writer.writeheader()
        writer.writerow({column: row.get(column, "") for column in RUNS_COLUMNS})


def write_json(path: Path, data) -> None:
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def egress_violation(proxy: isolation.EgressProxy) -> str | None:
    """A request of the run refused by the egress proxy voids it, like a WebFetch to a refused destination."""
    refused = proxy.refused("agent")
    if not refused:
        return None
    first = refused[0]
    return f"egress refused ({len(refused)}): {first['host'][:100]}:{first['port']} ({first['reason']})"


def run_product(args, sheet, schema: dict, product: dict, out: Path, env_source: dict,
                guard: DestinationGuard = PUBLIC_DESTINATIONS) -> dict:
    """One run; the egress proxy serves the isolated run and the Playwright quote check, its decisions are kept."""
    directory = out / sheet.id / product["gtin"]
    directory.mkdir(parents=True, exist_ok=True)
    proxy = isolation.EgressProxy(guard)
    try:
        return _run_product(args, sheet, schema, product, directory, env_source, guard, proxy)
    finally:
        proxy.close()
        proxy.write_events(directory / "egress.jsonl")


def _run_product(args, sheet, schema: dict, product: dict, directory: Path, env_source: dict,
                 guard: DestinationGuard, proxy: isolation.EgressProxy) -> dict:
    gtin = product["gtin"]
    prompt = render_prompt(sheet, product, date.today().isoformat())
    (directory / "prompt.md").write_text(prompt, encoding="utf-8")
    row = {"startedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"), "category": sheet.id,
           "gtin": gtin, "model": args.model, "sheetSha256": sheet.sha256,
           "promptSha256": hashlib.sha256(prompt.encode("utf-8")).hexdigest()}
    workdir = tempfile.mkdtemp(prefix="extended-eprel-cwd-")
    home = str(Path.home()) if args.inherit_home else tempfile.mkdtemp(prefix="extended-eprel-home-")
    proxy_dir = tempfile.mkdtemp(prefix="extended-eprel-proxy-")
    started = time.monotonic()
    try:
        env = build_env(home, env_source, args.inherit_home)
        command = build_command(args.claude, args.model, schema, args.max_turns, args.max_budget_usd)
        if args.isolate:
            socket_path = os.path.join(proxy_dir, "proxy.sock")
            proxy.listen_unix(socket_path, "agent")
            env.update(isolation.proxy_env())
            command = isolation.isolated_command(command, socket_path, args.rootlesskit)
        try:
            completed = subprocess.run(command, input=prompt, capture_output=True, text=True, cwd=workdir, env=env,
                                       timeout=args.run_timeout, check=False)
            stdout, stderr, timed_out = completed.stdout, completed.stderr, False
        except subprocess.TimeoutExpired as error:
            stdout = error.stdout.decode() if isinstance(error.stdout, bytes) else (error.stdout or "")
            stderr = error.stderr.decode() if isinstance(error.stderr, bytes) else (error.stderr or "")
            timed_out = True
    finally:
        shutil.rmtree(workdir, ignore_errors=True)
        shutil.rmtree(proxy_dir, ignore_errors=True)
        if not args.inherit_home:
            shutil.rmtree(home, ignore_errors=True)
    (directory / "transcript.jsonl").write_text(stdout, encoding="utf-8")
    if stderr.strip():
        (directory / "stderr.txt").write_text(stderr[-20000:], encoding="utf-8")
    parsed = parse_transcript(stdout.splitlines())
    row.update(_metrics(parsed, time.monotonic() - started))
    violation = sandbox_violation(parsed, guard)
    result = parsed["result"] or {}
    egress = egress_violation(proxy)
    if egress:
        return _fail(directory, row, "sandbox_violation", egress)
    if timed_out:
        return _fail(directory, row, "timeout", f"no result after {args.run_timeout} s")
    if violation and parsed["init"] is not None:
        return _fail(directory, row, "sandbox_violation", violation)
    if result.get("is_error") or "structured_output" not in result:
        text = str(result.get("result") or stderr or "no result event")[:300]
        status = "auth_error" if any(w in text.lower() for w in AUTH_ERRORS) else "agent_error"
        return _fail(directory, row, status, f"{result.get('terminal_reason', '')}: {text}")
    if violation:
        return _fail(directory, row, "sandbox_violation", violation)
    output = result["structured_output"]
    write_json(directory / "raw.json", {"gtin": gtin, "category": sheet.id, "model": args.model,
                                        "cliVersion": row["cliVersion"], "output": output})
    invalid = validate_output(output, schema, gtin)
    if invalid:
        return _fail(directory, row, "schema_invalid", invalid)
    store = PageStore(directory / "snapshots", host_delay=args.host_delay, guard=guard,
                      proxy=proxy.listen_tcp("check"))
    controlled = control(sheet, gtin, output, store)
    values = [v for p in controlled["parameters"].values() for v in p["values"]]
    kept = sum(1 for v in values if v["status"] == "kept")
    row.update(status="ok", valuesProposed=len(values), valuesKept=kept, valuesRejected=len(values) - kept)
    write_json(directory / "controlled.json", {
        "gtin": gtin, "category": sheet.id, "checkedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "model": args.model, "modelsUsed": row["modelsUsed"], "cliVersion": row["cliVersion"], "isolated": args.isolate,
        "sheetSha256": sheet.sha256, "promptSha256": row["promptSha256"], "consultedUrls": output["consultedUrls"],
        "remarks": output["remarks"], **controlled,
        "run": {k: row[k] for k in ("durationMs", "numTurns", "inputTokens", "outputTokens", "costUsd")},
    })
    (directory / "failed.json").unlink(missing_ok=True)
    return row


def _metrics(parsed: dict, elapsed: float) -> dict:
    init, result = parsed["init"] or {}, parsed["result"] or {}
    usage = result.get("usage") or {}
    server = usage.get("server_tool_use") or {}
    return {
        "cliVersion": init.get("claude_code_version", ""),
        "modelsUsed": " ".join(sorted((result.get("modelUsage") or {}).keys())),
        "durationMs": result.get("duration_ms", int(elapsed * 1000)),
        "durationApiMs": result.get("duration_api_ms", ""),
        "numTurns": result.get("num_turns", ""),
        "inputTokens": usage.get("input_tokens", ""),
        "cacheCreationInputTokens": usage.get("cache_creation_input_tokens", ""),
        "cacheReadInputTokens": usage.get("cache_read_input_tokens", ""),
        "outputTokens": usage.get("output_tokens", ""),
        "webSearchRequests": server.get("web_search_requests", ""),
        "webFetchRequests": server.get("web_fetch_requests", ""),
        "costUsd": result.get("total_cost_usd", ""),
        "toolsAvailable": " ".join(init.get("tools") or []),
        "toolCalls": " ".join(f"{k}={v}" for k, v in sorted(parsed["toolCalls"].items())),
        "permissionDenials": len(result.get("permission_denials") or []),
    }


def _fail(directory: Path, row: dict, status: str, detail: str) -> dict:
    row.update(status=status, detail=detail)
    write_json(directory / "failed.json", {"status": status, "detail": detail, "startedAt": row["startedAt"]})
    return row


def main(argv: list[str] | None = None, env_source: dict[str, str] | None = None,
         guard: DestinationGuard = PUBLIC_DESTINATIONS) -> int:
    """`env_source` and `guard` are for tests only (the local test site is on 127.0.0.1); the CLI has no option to
    relax the destination guard."""
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--sheet", type=Path, required=True, help="category sheet (categories/<id>.yml)")
    parser.add_argument("--sample", type=Path, required=True, help="JSON Lines sample: gtin, brand, model, offerNames")
    parser.add_argument("--out", type=Path, required=True, help="artefact directory, outside the repository")
    parser.add_argument("--model", default="claude-opus-5-5", help="model passed to --model (default %(default)s)")
    parser.add_argument("--batch-size", type=int, default=2, help="products run by this call (default %(default)s)")
    parser.add_argument("--pause", type=float, default=20, help="seconds between two runs (default %(default)s)")
    parser.add_argument("--run-timeout", type=int, default=420, help="seconds allowed per run (default %(default)s)")
    parser.add_argument("--max-wall", type=int, default=570,
                        help="no new run once elapsed + run timeout exceeds this many seconds (default %(default)s)")
    parser.add_argument("--max-turns", type=int, default=40, help="--max-turns per run (default %(default)s)")
    parser.add_argument("--max-budget-usd", type=float, help="optional --max-budget-usd per run")
    parser.add_argument("--host-delay", type=float, default=1.0, help="seconds between two requests to one host")
    parser.add_argument("--claude", default="claude", help="Claude Code executable (default %(default)s)")
    parser.add_argument("--inherit-home", action="store_true",
                        help="keep the caller's HOME (its own Claude Code login) instead of a fresh empty HOME")
    parser.add_argument("--isolate", action=argparse.BooleanOptionalAction, default=True,
                        help="run each claude in a network namespace behind the egress proxy (default: on)")
    parser.add_argument("--rootlesskit", default="rootlesskit", help="rootlesskit executable (default %(default)s)")
    args = parser.parse_args(argv)
    env_source = dict(os.environ) if env_source is None else env_source
    if args.isolate:
        isolation.check_available(args.rootlesskit)  # fail closed before any run

    out = check_out_dir(args.out)
    sheet = load_sheet(args.sheet)
    schema = build_schema(sheet)
    (out / sheet.id).mkdir(parents=True, exist_ok=True)
    write_json(out / sheet.id / "schema.json", schema)
    if not args.inherit_home:
        build_env("", env_source, False)  # fail before any run if no credential
    pending = [p for p in read_sample(args.sample) if not (out / sheet.id / p["gtin"] / "controlled.json").exists()]
    started = time.monotonic()
    done = 0
    for product in pending[:args.batch_size]:
        if done and time.monotonic() - started + args.pause + args.run_timeout > args.max_wall:
            print(f"stop: the next run could exceed --max-wall {args.max_wall} s", file=sys.stderr)
            break
        if done:
            time.sleep(args.pause)
        row = run_product(args, sheet, schema, product, out, env_source, guard)
        append_run(out, row)
        done += 1
        print(f"{sheet.id} {row['gtin']}: {row['status']} {row.get('detail', '')} kept={row.get('valuesKept', '')}/"
              f"{row.get('valuesProposed', '')} cost={row.get('costUsd', '')} turns={row.get('numTurns', '')}")
        if row["status"] == "auth_error":
            print("stop: authentication error", file=sys.stderr)
            return 2
    remaining = len(pending) - done
    print(f"{done} run(s), {remaining} product(s) left for {sheet.id}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
