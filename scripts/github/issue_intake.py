#!/usr/bin/env python3
"""Tell Growth that a human opened a GitHub issue, through the signed webhook of a Paperclip routine (GOU-5399).

* ``resolve`` reads the author type and the labels of the issue on the GitHub API, and writes the ``kind`` to send
  (``feedback`` or ``issue``) to ``$GITHUB_OUTPUT``. An issue opened by a bot gets an empty ``kind``: nothing to send.
* ``send`` posts ``{"number": ..., "kind": ...}`` to the webhook. It is the only command that needs the secrets.

The title, the text and the author are never used, printed nor sent: anyone can write them, and Growth reads the public
issue. The logs of this public repository are public too, so no message holds the webhook URL or its answer.

Standard library only. Procedure: ``docs/operations/github-issue-intake.md``.
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import http.client
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from typing import Any

KINDS = ("feedback", "issue")
USER_AGENT = "open4goods-issue-intake/1.0 (+https://nudger.fr)"
TIMEOUT_SECONDS = 20
# Waits before the second, third and fourth attempts. All attempts carry the same signature, so they must end within
# the 300 seconds that the webhook accepts.
RETRY_DELAYS_SECONDS = (5, 15, 45)


class IntakeError(Exception):
    """A failure whose message is safe to print in a public log."""


def issue_number(value: str) -> int:
    if not re.fullmatch(r"[1-9][0-9]{0,8}", value):
        raise argparse.ArgumentTypeError("the issue number must be a positive integer")
    return int(value)


def request(method: str, url: str, headers: dict[str, str], data: bytes | None = None) -> tuple[int, Any]:
    """Status and JSON body of the answer, retried while the failure looks temporary (network, 429, 5xx)."""
    failure = ""
    for delay in (0, *RETRY_DELAYS_SECONDS):
        if failure:
            print(f"{failure}, next attempt in {delay} s")
            time.sleep(delay)
        call = urllib.request.Request(url, data=data, method=method, headers={"User-Agent": USER_AGENT, **headers})
        try:
            with urllib.request.urlopen(call, timeout=TIMEOUT_SECONDS) as response:
                return response.status, parse_json(response.read())
        except urllib.error.HTTPError as error:
            if error.code != 429 and error.code < 500:
                return error.code, parse_json(error.read())
            failure = f"HTTP {error.code}"
        except (OSError, http.client.HTTPException) as error:
            failure = f"no answer ({type(error).__name__})"
    raise IntakeError(f"{failure} after {len(RETRY_DELAYS_SECONDS) + 1} attempts")


def parse_json(raw: bytes) -> Any:
    try:
        return json.loads(raw)
    except ValueError:
        return None


def resolve_kind(number: int) -> str:
    """``feedback`` or ``issue``, or an empty string for an issue opened by a bot."""
    api = os.environ.get("GITHUB_API_URL", "https://api.github.com")
    headers = {"Accept": "application/vnd.github+json", "Authorization": f"Bearer {os.environ['GITHUB_TOKEN']}"}
    status, issue = request("GET", f"{api}/repos/{os.environ['GITHUB_REPOSITORY']}/issues/{number}", headers)
    if status != 200 or not isinstance(issue, dict):
        raise IntakeError(f"issue {number} not readable: HTTP {status}")
    if "pull_request" in issue:
        raise IntakeError(f"{number} is a pull request, not an issue")
    if (issue["user"] or {}).get("type") == "Bot":  # the user of a deleted account is null
        return ""
    return "feedback" if any(label["name"] == "feedback" for label in issue["labels"]) else "issue"


def signed_intake(secret: str, number: int, kind: str, timestamp: int) -> tuple[bytes, dict[str, str]]:
    """Body and headers of a Paperclip routine webhook in HMAC mode: ``sha256=`` HMAC of ``<timestamp>.<body>``."""
    body = json.dumps({"number": number, "kind": kind}).encode("utf-8")
    signature = hmac.new(secret.encode("utf-8"), f"{timestamp}.".encode("ascii") + body, hashlib.sha256).hexdigest()
    return body, {"Content-Type": "application/json", "X-Paperclip-Timestamp": str(timestamp),
                  "X-Paperclip-Signature": f"sha256={signature}"}


def send(number: int, kind: str) -> None:
    url = os.environ.get("ISSUE_INTAKE_WEBHOOK_URL", "")
    secret = os.environ.get("ISSUE_INTAKE_WEBHOOK_SECRET", "")
    if not url or not secret:
        print(f"::warning::issue {number} not sent: ISSUE_INTAKE_WEBHOOK_URL or ISSUE_INTAKE_WEBHOOK_SECRET is not set")
        return
    # Signed once for all the attempts: Paperclip refuses a signature it has already accepted, so an attempt whose
    # answer was lost cannot create a second card.
    body, headers = signed_intake(secret, number, kind, int(time.time()))
    status, answer = request("POST", url, headers, body)
    answer = answer if isinstance(answer, dict) else {}
    if status == 409 and "replay" in str(answer.get("error", "")):
        print(f"issue {number} ({kind}) already received by the Growth routine")
        return
    # 202 only: a followed redirect turns the POST into a GET, which may answer 200 without delivering anything.
    if status != 202 or answer.get("status") == "failed":
        raise IntakeError(f"issue {number} refused by the webhook: HTTP {status}")
    if answer.get("status") == "test_received":
        print(f"::warning::issue {number} received as a setup test of the trigger: no card created")
        return
    print(f"issue {number} ({kind}) sent to the Growth routine")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n", 1)[0])
    commands = parser.add_subparsers(dest="command", required=True)
    resolve = commands.add_parser("resolve", help="write the kind of the issue to $GITHUB_OUTPUT")
    resolve.add_argument("--number", type=issue_number, required=True)
    sending = commands.add_parser("send", help="post the issue to the webhook of the Growth routine")
    sending.add_argument("--number", type=issue_number, required=True)
    sending.add_argument("--kind", choices=KINDS, required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "send":
            send(args.number, args.kind)
            return 0
        kind = resolve_kind(args.number)
        print(f"issue {args.number}: {kind or 'opened by a bot, nothing to send'}")
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            output.write(f"kind={kind}\n")
        return 0
    except IntakeError as error:
        print(f"::error::issue intake: {error}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
