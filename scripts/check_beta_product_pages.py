#!/usr/bin/env python3
"""Check real product pages after a beta deploy: HTTP 200 and a complete Product JSON-LD (GOU-3083).

For each page of ``--pages`` (default ``scripts/beta-product-pages.json``), requested on ``--base-url``,
the check requires:

- HTTP 200, after at most three 301/308 redirects that keep the same site, the same vertical prefix
  (``/<verticalHomeUrl>/``) and the same EAN (digits leading the last path segment): the batch
  regenerates ``names.url.fr``, so a listed slug may drift (GOU-3604). The page then passes with a
  "redirected to" note. Any other redirect (another EAN, another vertical, no vertical prefix, another
  site, a loop, more than three hops, a 302/307) fails with its target in the report;
- at least one ``<script type="application/ld+json">`` block, each one valid JSON;
- a ``Product`` node (top level, in a list or in ``@graph``) whose ``offers`` holds an
  ``AggregateOffer`` with a numeric ``lowPrice`` and a ``priceCurrency`` (#3750: Google rejects an
  ``AggregateOffer`` without them).

A page that answers 200 with valid JSON-LD but no ``Product`` or no ``AggregateOffer`` is a product
that lost its offers on beta (data drift, GOU-4294): it is a warning, listed in the report to be
replaced in ``scripts/beta-product-pages.json``, and does not fail the run alone. It fails when more
than half of the pages listed for its vertical are in that case (strictly: one page out of two is a
warning, two out of two fail), a likely rendering regression.

Every page is checked before the verdict: the report lists all the failures and warnings as Markdown
tables, on stdout and in ``$GITHUB_STEP_SUMMARY`` when set, then the exit code is 1 if any page failed.

Before the check, ``--wait-timeout`` seconds at most are spent waiting for the first page to answer
200 (services restarting after the deploy). Requests are sequential and spaced by ``--delay``
seconds; a 403 or 429 stops the run instead of retrying.

The protected beta is reached with the secrets of the ``beta`` GitHub Environment (GOU-3902):
``BETA_ACCESS_TOKEN`` is sent as the ``X-Nudger-Beta-Access`` header and ``BETA_BASIC_AUTH=user:password``
as ``Authorization: Basic``; both are sent when both are set (transition to the site SSO, GOU-3897).
The values are never printed. With ``--require-auth`` and neither variable set, the run fails at once
with an explicit error instead of checking pages that would answer 401.

Example::

    BETA_ACCESS_TOKEN=... python3 scripts/check_beta_product_pages.py --base-url https://beta.nudger.fr
"""

from __future__ import annotations

import argparse
import base64
import json
import math
import os
import re
import sys
import time
import urllib.error
import urllib.request
from collections.abc import Callable, Iterator
from dataclasses import dataclass
from html.parser import HTMLParser
from pathlib import Path
from typing import Any
from urllib.parse import urljoin, urlsplit

USER_AGENT = "open4goods-beta-product-check/1.0"
BASIC_AUTH_ENV = "BETA_BASIC_AUTH"
ACCESS_TOKEN_ENV = "BETA_ACCESS_TOKEN"
ACCESS_TOKEN_HEADER = "X-Nudger-Beta-Access"
DEFAULT_PAGES = Path(__file__).resolve().parent / "beta-product-pages.json"
JSON_LD_TYPE = "application/ld+json"
REDIRECT_STATUSES = (301, 308)
MAX_REDIRECTS = 3
_EAN = re.compile(r"^(\d+)-")
NO_PRODUCT = "no Product in JSON-LD"
NO_AGGREGATE_OFFER = "Product without AggregateOffer"
WITHOUT_OFFER = (NO_PRODUCT, NO_AGGREGATE_OFFER)


@dataclass(frozen=True)
class Page:
    vertical: str
    path: str


@dataclass(frozen=True)
class Response:
    status: int | None
    location: str | None
    body: str
    error: str | None = None


@dataclass(frozen=True)
class CheckResult:
    page: Page
    status: int | None
    problems: tuple[str, ...]
    redirected_to: str | None = None
    warnings: tuple[str, ...] = ()

    @property
    def ok(self) -> bool:
        return not self.problems


Fetch = Callable[[str], Response]


class SourceRefused(RuntimeError):
    """The site answered 403 or 429: the run stops instead of insisting."""


class _JsonLdParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.blocks: list[str] = []
        self._current: list[str] | None = None

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag == "script" and (dict(attrs).get("type") or "").strip().lower() == JSON_LD_TYPE:
            self._current = []

    def handle_data(self, data: str) -> None:
        if self._current is not None:
            self._current.append(data)

    def handle_endtag(self, tag: str) -> None:
        if tag == "script" and self._current is not None:
            self.blocks.append("".join(self._current))
            self._current = None


def load_pages(path: Path) -> list[Page]:
    document = json.loads(path.read_text(encoding="utf-8"))
    pages = [Page(entry["vertical"], entry["path"]) for entry in document["pages"]]
    if not pages:
        raise ValueError(f"{path} lists no page")
    return pages


def extract_json_ld(html: str) -> list[str]:
    parser = _JsonLdParser()
    parser.feed(html)
    parser.close()
    return parser.blocks


def _has_type(node: dict[str, Any], expected: str) -> bool:
    types = node.get("@type")
    return types == expected or (isinstance(types, list) and expected in types)


def _nodes(value: Any) -> Iterator[dict[str, Any]]:
    """Every object of a JSON-LD document: top level, lists and @graph, without entering a node's properties."""
    if isinstance(value, list):
        for item in value:
            yield from _nodes(item)
    elif isinstance(value, dict):
        yield value
        if "@graph" in value:
            yield from _nodes(value["@graph"])


def _is_number(value: Any) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value)


def product_problems(documents: list[Any]) -> list[str]:
    """Empty when a Product carries an AggregateOffer with a numeric lowPrice and a priceCurrency."""
    products = [node for document in documents for node in _nodes(document) if _has_type(node, "Product")]
    if not products:
        return [NO_PRODUCT]
    aggregates = [
        offer
        for product in products
        for offer in (product.get("offers") if isinstance(product.get("offers"), list) else [product.get("offers")])
        if isinstance(offer, dict) and _has_type(offer, "AggregateOffer")
    ]
    if not aggregates:
        return [NO_AGGREGATE_OFFER]
    for offer in aggregates:
        if _is_number(offer.get("lowPrice")) and isinstance(offer.get("priceCurrency"), str) and offer["priceCurrency"]:
            return []
    offer = aggregates[0]
    if "lowPrice" not in offer:
        return ["AggregateOffer without lowPrice"]
    if not _is_number(offer["lowPrice"]):
        return [f"AggregateOffer lowPrice is not a number: {json.dumps(offer['lowPrice'])[:40]}"]
    return ["AggregateOffer without priceCurrency"]


def evaluate(page: Page, response: Response) -> CheckResult:
    if response.error:
        return CheckResult(page, None, (f"request failed: {response.error}",))
    if response.status != 200:
        detail = f" -> {response.location}" if response.location else ""
        return CheckResult(page, response.status, (f"HTTP {response.status}{detail}",))
    blocks = extract_json_ld(response.body)
    if not blocks:
        return CheckResult(page, 200, ("no application/ld+json block",))
    problems: list[str] = []
    documents: list[Any] = []
    for index, block in enumerate(blocks, start=1):
        try:
            documents.append(json.loads(block))
        except json.JSONDecodeError as error:
            problems.append(f"JSON-LD block {index} invalid: {error.msg} at line {error.lineno}")
    found = product_problems(documents)
    if not problems and found and found[0] in WITHOUT_OFFER:
        return CheckResult(page, 200, (), warnings=tuple(found))
    problems.extend(found)
    return CheckResult(page, 200, tuple(problems))


def beta_auth_headers() -> dict[str, str]:
    """Beta access headers: the access token first, Basic auth as the fallback, both during the transition."""
    headers = {}
    token = os.environ.get(ACCESS_TOKEN_ENV)
    if token:
        headers[ACCESS_TOKEN_HEADER] = token
    credentials = os.environ.get(BASIC_AUTH_ENV)
    if credentials:
        headers["Authorization"] = "Basic " + base64.b64encode(credentials.encode("utf-8")).decode("ascii")
    return headers


def request_headers() -> dict[str, str]:
    return {"User-Agent": USER_AGENT, "Accept": "text/html", "Cache-Control": "no-cache", **beta_auth_headers()}


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D102
        return None


def http_fetch(timeout: float) -> Fetch:
    opener = urllib.request.build_opener(_NoRedirect)

    def fetch(url: str) -> Response:
        request = urllib.request.Request(url, headers=request_headers())
        try:
            with opener.open(request, timeout=timeout) as response:
                charset = response.headers.get_content_charset() or "utf-8"
                return Response(response.status, None, response.read().decode(charset, errors="replace"))
        except urllib.error.HTTPError as error:
            if error.code in (403, 429):
                raise SourceRefused(f"{url} answered {error.code}") from error
            return Response(error.code, error.headers.get("Location"), "")
        except (urllib.error.URLError, TimeoutError, ConnectionError) as error:
            return Response(None, None, "", str(getattr(error, "reason", error)))

    return fetch


def wait_until_ready(
    url: str,
    fetch: Fetch,
    wait_timeout: float,
    interval: float,
    sleep: Callable[[float], None] = time.sleep,
    clock: Callable[[], float] = time.monotonic,
) -> Response:
    """Polls ``url`` until it answers 200, a 301/308 (checked later), 401 (no point waiting) or ``wait_timeout`` seconds have passed."""
    deadline = clock() + wait_timeout
    attempt = 0
    while True:
        attempt += 1
        response = fetch(url)
        if response.status in (200, 401, *REDIRECT_STATUSES) or clock() + interval > deadline:
            return response
        print(f"Waiting for {url}: {response.status or response.error} (attempt {attempt})", flush=True)
        sleep(interval)


def _vertical_prefix(path: str) -> str | None:
    """``/<verticalHomeUrl>/`` of a product path, ``None`` when the path has a single segment."""
    segments = path.split("/")
    return f"/{segments[1]}/" if len(segments) > 2 and segments[1] else None


def _ean(path: str) -> str | None:
    match = _EAN.match(path.rsplit("/", 1)[-1])
    return match.group(1) if match else None


def redirect_problem(page: Page, base_url: str, location: str | None) -> tuple[str | None, str | None]:
    """``(target path, None)`` when the redirect may be followed, else ``(target, reason)``."""
    if not location:
        return None, "redirect without Location"
    target = urlsplit(urljoin(base_url + page.path, location))
    base = urlsplit(base_url)
    if (target.scheme, target.netloc) != (base.scheme, base.netloc):
        return location, "redirect to another site"
    path = target.path
    full = path + (f"?{target.query}" if target.query else "")
    prefix = _vertical_prefix(page.path)
    if _vertical_prefix(path) is None:
        return full, f"redirect without the vertical prefix {prefix}"
    if not path.startswith(prefix or "/"):
        return full, f"redirect to another vertical than {prefix}"
    if _ean(path) != _ean(page.path):
        return full, f"redirect to another EAN than {_ean(page.path)}"
    return full, None


def fetch_following(page: Page, base_url: str, fetch: Fetch) -> CheckResult:
    """Requests the page, follows the 301/308 redirects that keep its EAN and vertical, then evaluates it."""
    path = page.path
    visited = {path}
    for _hop in range(MAX_REDIRECTS + 1):
        response = fetch(base_url + path)
        if response.error or response.status not in REDIRECT_STATUSES:
            result = evaluate(page, response)
            if path == page.path:
                return result
            return CheckResult(page, result.status, result.problems, path, result.warnings)
        target, reason = redirect_problem(page, base_url, response.location)
        shown = target or "-"
        if reason:
            return CheckResult(page, response.status, (f"HTTP {response.status} -> {shown}: {reason}",))
        if target in visited:
            return CheckResult(page, response.status, (f"HTTP {response.status} -> {shown}: redirect loop",))
        visited.add(target)
        path = target
    return CheckResult(page, response.status, (f"HTTP {response.status} -> {shown}: more than {MAX_REDIRECTS} redirects",))


def fail_vertical_majority(pages: list[Page], results: list[CheckResult]) -> list[CheckResult]:
    """Turns the warnings into failures in every vertical where more than half of the listed pages have one."""
    listed: dict[str, int] = {}
    for page in pages:
        listed[page.vertical] = listed.get(page.vertical, 0) + 1
    warned: dict[str, int] = {}
    for result in results:
        if result.warnings:
            warned[result.page.vertical] = warned.get(result.page.vertical, 0) + 1
    checked: list[CheckResult] = []
    for result in results:
        vertical = result.page.vertical
        if result.warnings and warned[vertical] * 2 > listed[vertical]:
            reason = f"{warned[vertical]}/{listed[vertical]} pages of {vertical} without offer: rendering regression?"
            result = CheckResult(result.page, result.status, (*result.warnings, reason), result.redirected_to)
        checked.append(result)
    return checked


def check_pages(
    base_url: str, pages: list[Page], fetch: Fetch, delay: float, sleep=time.sleep
) -> tuple[list[CheckResult], str | None]:
    """Results of every page, or of the pages checked before a 403/429 and the reason of the stop."""
    results: list[CheckResult] = []
    for index, page in enumerate(pages):
        if index and delay > 0:
            sleep(delay)
        try:
            results.append(fetch_following(page, base_url, fetch))
        except SourceRefused as error:
            stopped = f"{error}; the run stops instead of retrying ({len(pages) - index} page(s) not checked)"
            return fail_vertical_majority(pages, results), stopped
    return fail_vertical_majority(pages, results), None


def _cell(text: str) -> str:
    return text.replace("|", "\\|").replace("\n", " ")


def report(base_url: str, results: list[CheckResult], stopped: str | None = None) -> str:
    failures = [result for result in results if not result.ok]
    warned = [result for result in results if result.ok and result.warnings]
    summary = f"{len(results)} page(s) checked on {base_url}: {len(results) - len(failures)} OK, {len(failures)} failing."
    if warned:
        summary += f" {len(warned)} OK page(s) with a warning."
    lines = ["### Beta product pages check", "", summary]
    if stopped:
        lines += ["", f"**Stopped:** {_cell(stopped)}"]
    if failures:
        lines += ["", "| Vertical | Page | HTTP | Problems |", "| --- | --- | --- | --- |"]
        for result in failures:
            status = str(result.status) if result.status is not None else "-"
            lines.append(
                f"| {result.page.vertical} | `{_cell(result.page.path)}` | {status} | {_cell('; '.join(result.problems))} |"
            )
    if warned:
        lines += [
            "",
            f"{len(warned)} page(s) without offer on beta (data drift, the run does not fail for them):",
            "",
            "| Vertical | Page | Warning |",
            "| --- | --- | --- |",
        ]
        for result in warned:
            note = "; ".join(result.warnings) + ": product without offer, replace it in `scripts/beta-product-pages.json`"
            lines.append(f"| {result.page.vertical} | `{_cell(result.page.path)}` | {_cell(note)} |")
    redirected = [result for result in results if result.ok and result.redirected_to]
    if redirected:
        lines += [
            "",
            f"{len(redirected)} page(s) passed after a redirect (refresh `scripts/beta-product-pages.json`):",
            "",
            "| Vertical | Page | Note |",
            "| --- | --- | --- |",
        ]
        for result in redirected:
            lines.append(
                f"| {result.page.vertical} | `{_cell(result.page.path)}` | redirected to `{_cell(result.redirected_to)}` |"
            )
    return "\n".join(lines) + "\n"


def publish(text: str) -> None:
    print(text, end="", flush=True)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(text)


def main(argv: list[str] | None = None, fetch: Fetch | None = None, sleep=time.sleep) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base-url", default="https://beta.nudger.fr", help="Site root, without trailing slash.")
    parser.add_argument("--pages", type=Path, default=DEFAULT_PAGES, help="JSON list of the pages to check.")
    parser.add_argument("--timeout", type=float, default=30.0, help="Seconds per request.")
    parser.add_argument("--delay", type=float, default=0.5, help="Seconds between two checked pages.")
    parser.add_argument("--wait-timeout", type=float, default=0.0, help="Seconds to wait for the first page.")
    parser.add_argument("--wait-interval", type=float, default=15.0, help="Seconds between two readiness probes.")
    parser.add_argument(
        "--require-auth",
        action="store_true",
        help=f"Fail at once when neither {ACCESS_TOKEN_ENV} nor {BASIC_AUTH_ENV} is set.",
    )
    args = parser.parse_args(argv)
    base_url = args.base_url.rstrip("/")

    if args.require_auth and not beta_auth_headers():
        message = f"neither {ACCESS_TOKEN_ENV} nor {BASIC_AUTH_ENV} is set: beta product pages cannot be checked."
        print(f"::error title=Beta product pages check failed::{message}")
        publish(f"### Beta product pages check\n\nFailed: {message}\n")
        return 1

    pages = load_pages(args.pages)
    fetch = fetch or http_fetch(args.timeout)
    if args.wait_timeout > 0:
        try:
            ready = wait_until_ready(base_url + pages[0].path, fetch, args.wait_timeout, args.wait_interval, sleep)
        except SourceRefused as error:
            publish(report(base_url, [], f"{error}; the run stops instead of retrying"))
            return 1
        if ready.status not in (200, *REDIRECT_STATUSES):
            stopped = f"{pages[0].path} not ready after {args.wait_timeout:.0f} s: {ready.status or ready.error}"
            if ready.status == 401:
                stopped = f"HTTP 401 on {pages[0].path}: set {ACCESS_TOKEN_ENV} or {BASIC_AUTH_ENV} (beta access)"
            publish(report(base_url, [], stopped))
            return 1
    results, stopped = check_pages(base_url, pages, fetch, args.delay, sleep)
    publish(report(base_url, results, stopped))
    return 0 if not stopped and all(result.ok for result in results) else 1


if __name__ == "__main__":
    sys.exit(main())
