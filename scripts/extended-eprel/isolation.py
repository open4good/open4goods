#!/usr/bin/env python3
"""Network isolation of the Extended EPREL collect runs (GOU-3494).

The build host also serves the beta: a page read by the agent must not make it reach a local service. Each `claude -p`
run executes in a network namespace that has only its own loopback (`rootlesskit --net=none --pidns`: user namespace
of the calling user, no root, no Docker). The host's loopback, its other interfaces and every private range are
unreachable by construction, whatever the spelling of the address. The run's only way out is an HTTP proxy:

    claude (no capability) -> 127.0.0.1:3128 in the namespace (shim) -> Unix socket -> EgressProxy (launcher)

EgressProxy accepts CONNECT (HTTPS) and absolute-form requests (plain HTTP), resolves the name itself, refuses any
port other than 80 and 443 and any address refused by the destination guard (not public, or one of this host's
addresses), then connects to the checked address: no second resolution, so no DNS rebinding. Every decision is
recorded (egress.jsonl). The Playwright quote check uses the same proxy through a TCP listener on 127.0.0.1.

`python3 isolation.py shim --socket <path> --port <port> -- <command>` is the part that runs inside the namespace.
"""

from __future__ import annotations

import argparse
import contextlib
import json
import os
import selectors
import socket
import subprocess
import sys
import threading
import urllib.parse
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from quote_check import PUBLIC_DESTINATIONS, DestinationGuard, DestinationRefused  # noqa: E402

NAMESPACE_PROXY_PORT = 3128  # inside the run's own network namespace: no clash with the host or another run
CONNECT_TIMEOUT_SECONDS = 15
IDLE_TIMEOUT_SECONDS = 300
MAX_HEAD_BYTES = 64 * 1024
HOP_HEADERS = {b"connection", b"keep-alive", b"proxy-connection", b"proxy-authorization", b"proxy-authenticate"}
DROP_CAPABILITIES = ("setpriv", "--no-new-privs", "--inh-caps=-all", "--ambient-caps=-all", "--bounding-set=-all", "--")


def isolated_command(command: list[str], socket_path: str, rootlesskit: str = "rootlesskit") -> list[str]:
    """`command` run in a new user, network (loopback only) and PID namespace, behind the shim, without any
    capability (setpriv), so that it cannot reconfigure the namespace."""
    return [rootlesskit, "--net=none", "--pidns", sys.executable, "-I", str(Path(__file__).resolve()), "shim",
            "--socket", socket_path, "--port", str(NAMESPACE_PROXY_PORT), "--", *DROP_CAPABILITIES, *command]


def proxy_env(port: int = NAMESPACE_PROXY_PORT) -> dict[str, str]:
    """Proxy variables of the isolated run (the CLI and its WebFetch honour HTTPS_PROXY)."""
    url = f"http://127.0.0.1:{port}"
    return {"HTTPS_PROXY": url, "HTTP_PROXY": url, "https_proxy": url, "http_proxy": url}


def check_available(rootlesskit: str = "rootlesskit") -> None:
    """Fails before any run if the isolated namespace cannot be created (no rootlesskit, user namespaces refused)."""
    try:
        completed = subprocess.run([rootlesskit, "--net=none", "--pidns", *DROP_CAPABILITIES, "true"],
                                   capture_output=True, text=True, timeout=30, check=False,
                                   env={"PATH": os.environ.get("PATH", "/usr/bin:/bin")})
    except (OSError, subprocess.TimeoutExpired) as error:
        raise SystemExit(f"network isolation unavailable ({error}); --no-isolate runs without it") from error
    if completed.returncode != 0:
        raise SystemExit(f"network isolation unavailable: {completed.stderr.strip()[-300:]}; "
                         "--no-isolate runs without it")


def relay(first: socket.socket, second: socket.socket, idle_timeout: float = IDLE_TIMEOUT_SECONDS) -> None:
    """Copies bytes both ways until both sides are closed or nothing moves for `idle_timeout` seconds."""
    peers = {first: second, second: first}
    with selectors.DefaultSelector() as selector:
        for sock in peers:
            sock.settimeout(idle_timeout)  # bounds a blocked sendall
            selector.register(sock, selectors.EVENT_READ)
        open_sides = set(peers)
        try:
            while open_sides:
                ready = selector.select(idle_timeout)
                if not ready:
                    return
                for key, _ in ready:
                    source = key.fileobj
                    data = source.recv(65536)
                    if data:
                        peers[source].sendall(data)
                    else:
                        selector.unregister(source)
                        open_sides.discard(source)
                        with contextlib.suppress(OSError):
                            peers[source].shutdown(socket.SHUT_WR)
        except OSError:
            return
        finally:
            for sock in peers:
                sock.close()


def read_head(conn: socket.socket) -> tuple[bytes, bytes]:
    """Request line and headers (up to the empty line), and the bytes already received after them."""
    data = b""
    while b"\r\n\r\n" not in data:
        if len(data) > MAX_HEAD_BYTES:
            raise ValueError("request head too long")
        chunk = conn.recv(65536)
        if not chunk:
            raise ValueError("connection closed before the request head")
        data += chunk
    head, _, rest = data.partition(b"\r\n\r\n")
    return head, rest


class EgressProxy:
    """HTTP proxy that only reaches destinations accepted by `guard` (the real guard, or a test guard). Listeners are
    added with listen_unix (the isolated run) and listen_tcp (Playwright); `events` lists every decision."""

    def __init__(self, guard: DestinationGuard = PUBLIC_DESTINATIONS, connect_timeout: float = CONNECT_TIMEOUT_SECONDS,
                 idle_timeout: float = IDLE_TIMEOUT_SECONDS) -> None:
        self.guard = guard
        self.connect_timeout = connect_timeout
        self.idle_timeout = idle_timeout
        self.events: list[dict] = []
        self._lock = threading.Lock()
        self._listeners: list[socket.socket] = []
        self._closed = threading.Event()

    def listen_unix(self, path: str, label: str) -> None:
        listener = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        listener.bind(path)
        os.chmod(path, 0o600)
        listener.listen(64)
        self._serve(listener, label)

    def listen_tcp(self, label: str) -> str:
        """Proxy URL on 127.0.0.1 with a free port."""
        listener = socket.create_server(("127.0.0.1", 0), backlog=64)
        self._serve(listener, label)
        return f"http://127.0.0.1:{listener.getsockname()[1]}"

    def close(self) -> None:
        self._closed.set()
        for listener in self._listeners:
            listener.close()

    def refused(self, source: str | None = None) -> list[dict]:
        with self._lock:
            return [e for e in self.events if e["decision"] == "refused" and source in (None, e["from"])]

    def write_events(self, path: Path) -> None:
        with self._lock:
            lines = [json.dumps(event, ensure_ascii=False) for event in self.events]
        path.write_text("".join(line + "\n" for line in lines), encoding="utf-8")

    def _serve(self, listener: socket.socket, label: str) -> None:
        listener.settimeout(0.5)
        self._listeners.append(listener)
        threading.Thread(target=self._accept_loop, args=(listener, label), daemon=True).start()

    def _accept_loop(self, listener: socket.socket, label: str) -> None:
        while not self._closed.is_set():
            try:
                conn, _ = listener.accept()
            except TimeoutError:
                continue
            except OSError:
                return
            conn.settimeout(self.idle_timeout)
            threading.Thread(target=self._handle, args=(conn, label), daemon=True).start()

    def _record(self, source: str, method: str, host: str, port, decision: str, **details) -> None:
        event = {"at": datetime.now(timezone.utc).isoformat(timespec="seconds"), "from": source, "method": method,
                 "host": host, "port": port, "decision": decision, **details}
        with self._lock:
            self.events.append(event)

    def _handle(self, conn: socket.socket, source: str) -> None:
        method, host, port = "?", "", None
        try:
            head, rest = read_head(conn)
            request_line, _, headers = head.partition(b"\r\n")
            method, target, version = request_line.decode("latin-1").split(" ")
            if method == "CONNECT":
                parts = urllib.parse.urlsplit("//" + target)
                host, port = parts.hostname or "", parts.port
                if port is None:
                    raise ValueError("CONNECT without port")
            else:
                parts = urllib.parse.urlsplit(target)
                if parts.scheme != "http":
                    raise ValueError("not an absolute http URL")
                host, port = parts.hostname or "", parts.port or 80
        except (ValueError, OSError) as error:
            self._record(source, method, host, port, "invalid", reason=str(error)[:200])
            self._reply_and_close(conn, b"400 Bad Request")
            return
        try:
            upstream, address = self._connect(host, port)
        except DestinationRefused as error:
            self._record(source, method, host, port, "refused", reason=str(error))
            self._reply_and_close(conn, b"403 Forbidden")
            return
        except OSError as error:
            self._record(source, method, host, port, "failed", reason=f"{type(error).__name__}: {error}"[:200])
            self._reply_and_close(conn, b"502 Bad Gateway")
            return
        self._record(source, method, host, port, "allowed", address=address)
        try:
            if method == "CONNECT":
                conn.sendall(b"HTTP/1.1 200 Connection established\r\n\r\n")
                if rest:
                    upstream.sendall(rest)
            else:
                path = urllib.parse.urlunsplit(("", "", parts.path or "/", parts.query, ""))
                kept = [line for line in headers.split(b"\r\n")
                        if line and line.split(b":", 1)[0].strip().lower() not in HOP_HEADERS]
                # One request per connection: the next one may name another host and must be checked again.
                upstream.sendall(b"\r\n".join([f"{method} {path} {version}".encode("latin-1"), *kept,
                                               b"Connection: close", b"", b""]) + rest)
        except OSError:
            upstream.close()
            conn.close()
            return
        relay(conn, upstream, self.idle_timeout)

    def _connect(self, host: str, port: int) -> tuple[socket.socket, str]:
        """Connection to the first reachable checked address; the connected address is checked again."""
        error: OSError = OSError(f"{host} has no reachable address")
        for address in self.guard.check_host(host, port):
            try:
                upstream = socket.create_connection((address, port), timeout=self.connect_timeout)
            except OSError as failure:
                error = failure
                continue
            try:
                self.guard.check_address(upstream.getpeername()[0])
            except DestinationRefused:
                upstream.close()
                raise
            upstream.settimeout(self.idle_timeout)
            return upstream, address
        raise error

    @staticmethod
    def _reply_and_close(conn: socket.socket, status: bytes) -> None:
        with contextlib.suppress(OSError):
            conn.sendall(b"HTTP/1.1 " + status + b"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        conn.close()


def shim(argv: list[str]) -> int:
    """Inside the namespace: brings the proxy (Unix socket) to 127.0.0.1:<port>, then runs the command with the
    environment received, minus rootlesskit's own variables, and returns its exit code."""
    parser = argparse.ArgumentParser(prog="isolation.py shim")
    parser.add_argument("--socket", required=True)
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args(argv)
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    listener = socket.create_server(("127.0.0.1", args.port), backlog=64)

    def forward() -> None:
        while True:
            conn, _ = listener.accept()
            upstream = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
            try:
                upstream.connect(args.socket)
            except OSError:
                upstream.close()
                conn.close()
                continue
            threading.Thread(target=relay, args=(conn, upstream), daemon=True).start()

    threading.Thread(target=forward, daemon=True).start()
    env = {key: value for key, value in os.environ.items() if not key.lstrip("_").startswith("ROOTLESSKIT")}
    try:
        return subprocess.run(command, env=env, check=False).returncode
    except OSError as error:
        print(f"isolation shim: {error}", file=sys.stderr)
        return 127


def main(argv: list[str] | None = None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    if argv[:1] == ["shim"]:
        return shim(argv[1:])
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
