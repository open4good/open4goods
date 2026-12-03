"""Quote control of the Extended EPREL collect (POC GOU-3274).

The script downloads every URL the agent cites (plain HTTP, Playwright fallback when the page has no text, as the
former UrlFetchingService did), keeps a snapshot (text, sha256, date) and keeps a value only if:
- the normalised quote is on the page and is not trivially short;
- the quote contains the value;
- the identity proof is on the same page (and is the input GTIN when its type is GTIN);
- the unit is admitted by the sheet and the value parses (numbers);
- the scope is admitted by the sheet.
Otherwise the value is rejected with a motif. No 403/429 bypass: a refused page rejects its values.

The cited URLs come from an agent that reads untrusted pages: every request (URL, each redirect, the address actually
connected, every Playwright sub-request) must reach a public address that is not one of this host's own addresses, on
port 80 or 443 (DestinationGuard), otherwise nothing is requested and the values are rejected (fetch_refused).
"""

from __future__ import annotations

import functools
import contextlib
import hashlib
import http.client
import io
import ipaddress
import json
import re
import socket
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, timezone
from decimal import Decimal, InvalidOperation
from html.parser import HTMLParser
from pathlib import Path

from sheet import Parameter, Sheet, normalize_unit

USER_AGENT = "Mozilla/5.0 (compatible; NudgerExtendedEprel/0.1; +https://nudger.fr)"
TIMEOUT_SECONDS = 20
MAX_BYTES = 15 * 1024 * 1024
MIN_PAGE_CHARS = 200
MIN_QUOTE_CHARS = 8
HOST_DELAY_SECONDS = 1.0

MAX_REDIRECTS = 10
REDIRECT_CODES = {301, 302, 303, 307, 308}
ALLOWED_PORTS = frozenset({80, 443})

MOTIFS = (
    "fetch_refused",  # destination not public (private, loopback, link-local... address) or port other than 80/443
    "fetch_blocked",  # HTTP 401, 403 or 429: no bypass
    "fetch_failed",  # other HTTP error, network error, unsupported content
    "page_empty",  # no text, even after the Playwright fallback
    "quote_too_short",
    "quote_not_on_page",
    "value_not_in_quote",
    "identity_not_on_page",
    "identity_gtin_mismatch",
    "unit_not_admitted",
    "value_unparseable",
    "scope_not_admitted",
)

# Motifs re-checked on the Playwright version of an HTTP page.
RENDER_RETRY = {"quote_not_on_page", "value_not_in_quote", "identity_not_on_page"}

_TRANSLATE = str.maketrans({
    "‘": "'", "’": "'", "‚": "'", "‛": "'", "′": "'",
    "“": '"', "”": '"', "„": '"', "«": '"', "»": '"', "″": '"',
    "‐": "-", "‑": "-", "‒": "-", "–": "-", "—": "-", "−": "-",
    "œ": "oe", "Œ": "oe", "æ": "ae", "Æ": "ae",
})
# Markup that WebFetch (HTML to Markdown) or a table layout adds or removes: never significant in a quote.
_SEPARATORS = re.compile(r"[\s|*_#>`~:   ​]+")


def normalize(text: str) -> str:
    """Comparable form of a page or a quote: case, accents, spaces, typographic quotes and dashes, Markdown and table
    markup (| * _ # > ` ~) and colons do not count."""
    text = unicodedata.normalize("NFKC", text).translate(_TRANSLATE)
    text = "".join(c for c in unicodedata.normalize("NFKD", text) if not unicodedata.combining(c)).casefold()
    return _SEPARATORS.sub(" ", text).strip()


def parse_number(text: str) -> Decimal | None:
    """Decimal value of a number written on a page ("1,8", "1.8", "1 800", "1.234,5"); None if ambiguous
    ("1,800" or "1.800" alone: thousands or decimals) or not a number."""
    compact = re.sub(r"[\s  ']", "", text.strip())
    if not re.fullmatch(r"[+-]?[0-9][0-9.,]*", compact):
        return None
    if "," in compact and "." in compact:
        decimal_mark = "," if compact.rfind(",") > compact.rfind(".") else "."
        thousands = "." if decimal_mark == "," else ","
        compact = compact.replace(thousands, "").replace(decimal_mark, ".")
    elif compact.count(",") + compact.count(".") == 1:
        mark = "," if "," in compact else "."
        if re.fullmatch(r"[+-]?[0-9]{1,3}[.,][0-9]{3}", compact):
            return None
        compact = compact.replace(mark, ".")
    elif compact.count(",") + compact.count(".") > 1:
        return None
    try:
        return Decimal(compact)
    except InvalidOperation:
        return None


def contains_term(haystack: str, needle: str) -> bool:
    """`needle` appears in `haystack` (both normalised) and is not glued to a digit (8 does not match 1,8 or 18)."""
    if not needle:
        return False
    pattern = r"(?<![0-9])(?<![0-9][.,])" + re.escape(needle) + r"(?![0-9])(?![.,][0-9])"
    return re.search(pattern, haystack) is not None


def value_in_quote(value: str, quote: str, kind: str) -> bool:
    if kind == "boolean":
        return True  # the quote states the fact; a yes/no word is not required (QA reference set measures it)
    norm_value, norm_quote = normalize(value), normalize(quote)
    if contains_term(norm_quote, norm_value):
        return True
    if kind != "number":
        return False
    expected = parse_number(value)
    if expected is None:
        return False
    tokens = re.findall(r"[0-9]+(?:[.,][0-9]+)*", quote) + re.findall(r"[0-9]{1,3}(?:[   ][0-9]{3})+", quote)
    return any(parse_number(token) == expected for token in tokens)


def gtin_digits(text: str) -> str:
    return re.sub(r"[^0-9]", "", text).lstrip("0")


class DestinationRefused(Exception):
    """The URL, a redirect or the connected address is not a public HTTP(S) destination. Not an OSError, so that
    urllib does not wrap it into a URLError."""


# IPv6 prefixes that carry an IPv4 address in their last 32 bits (NAT64): the embedded address is checked too.
_NAT64 = (ipaddress.ip_network("64:ff9b::/96"), ipaddress.ip_network("64:ff9b:1::/48"))


def public_address(address: str) -> bool:
    """True if `address` is a global unicast address: not private, loopback, link-local, shared (100.64/10),
    reserved, multicast or unspecified, and no IPv4 address embedded in an IPv6 one (mapped, 6to4, Teredo, NAT64)
    is either."""
    ip = ipaddress.ip_address(address.split("%", 1)[0])
    if ip.version == 6 and ip.ipv4_mapped:
        ip = ip.ipv4_mapped  # ::ffff:0:0/96 itself is not global (Python 3.12): judge the IPv4 address
    candidates = [ip]
    if ip.version == 6:
        candidates += [embedded for embedded in (ip.sixtofour, ip.teredo and ip.teredo[1]) if embedded]
        if any(ip in network for network in _NAT64):
            candidates.append(ipaddress.IPv4Address(int(ip) & 0xFFFFFFFF))
    return all(candidate.is_global and not (candidate.is_multicast or candidate.is_reserved
                                            or candidate.is_unspecified) for candidate in candidates)


def local_ipv4(fib_trie: str) -> set[str]:
    """IPv4 addresses of this host's interfaces, from /proc/net/fib_trie (an address line followed by `/32 host
    LOCAL`)."""
    addresses, previous = set(), ""
    for line in fib_trie.splitlines():
        line = line.strip()
        if line == "/32 host LOCAL" and previous.startswith("|-- "):
            addresses.add(previous[4:])
        previous = line
    return addresses


def local_ipv6(if_inet6: str) -> set[str]:
    """IPv6 addresses of this host's interfaces, from /proc/net/if_inet6 (32 hexadecimal digits per line)."""
    return {str(ipaddress.IPv6Address(int(line.split()[0], 16))) for line in if_inet6.splitlines() if line.strip()}


def host_addresses() -> set[ipaddress.IPv4Address | ipaddress.IPv6Address]:
    """Every address of this host's interfaces, read at each call (interfaces come and go). Its public address is
    global, but a connection from the host to it reaches the services it serves (the beta) without the external
    firewall: it is refused like the private ranges."""
    addresses = {"127.0.0.1", "::1"}
    for path, parse in (("/proc/net/fib_trie", local_ipv4), ("/proc/net/if_inet6", local_ipv6)):
        with contextlib.suppress(OSError, ValueError):
            addresses |= parse(Path(path).read_text(encoding="ascii"))
    return {ipaddress.ip_address(address) for address in addresses}


def destination_allowed(address: str) -> bool:
    """A public address (public_address) that is not one of this host's own addresses (IPv4 mapped in IPv6 too)."""
    if not public_address(address):
        return False
    ip = ipaddress.ip_address(address.split("%", 1)[0])
    if ip.version == 6 and ip.ipv4_mapped:
        ip = ip.ipv4_mapped
    return ip not in host_addresses()


def resolve(host: str) -> list[str]:
    """Every address of `host` (IP literals included); OSError if it does not resolve."""
    return sorted({info[4][0] for info in socket.getaddrinfo(host, None, type=socket.SOCK_STREAM)})


class DestinationGuard:
    """Refuses a URL whose scheme is not http(s), whose port is not 80 or 443, or whose host resolves to at least one
    non-public address or one of this host's addresses. Resolver, address rule and ports are injectable for tests only
    (the CLI has no option)."""

    def __init__(self, resolver=resolve, address_allowed=destination_allowed, ports=ALLOWED_PORTS) -> None:
        self.resolver = resolver
        self.address_allowed = address_allowed
        self.ports = ports

    def check_url(self, url: str) -> None:
        """Raises DestinationRefused for a refused destination, OSError if the host does not resolve."""
        parts = urllib.parse.urlsplit(url)
        if parts.scheme not in {"http", "https"}:
            raise DestinationRefused(f"scheme {parts.scheme!r}")
        try:
            port = parts.port
        except ValueError as error:
            raise DestinationRefused("invalid port") from error
        self.check_host(parts.hostname, port)

    def check_host(self, host: str | None, port: int | None) -> list[str]:
        """Every address of `host` once checked (port None: the scheme's default); raises DestinationRefused for a
        refused destination, OSError if the host does not resolve. The egress proxy connects to these addresses."""
        if self.ports is not None and port is not None and port not in self.ports:
            raise DestinationRefused(f"port {port}")
        if not host:
            raise DestinationRefused("no host")
        try:
            addresses = [str(ipaddress.ip_address(host.split("%", 1)[0]))]  # IP literal: no resolution
        except ValueError:
            addresses = self.resolver(host)
        if not addresses:
            raise OSError(f"{host} has no address")
        for address in addresses:
            self.check_address(address)
        return addresses

    def check_address(self, address: str) -> None:
        try:
            allowed = self.address_allowed(address)
        except ValueError:
            allowed = False
        if not allowed:
            raise DestinationRefused(f"non-public address {address}")


PUBLIC_DESTINATIONS = DestinationGuard()


class _GuardedHTTPConnection(http.client.HTTPConnection):
    """Checks the address actually connected before sending the request: a host that resolved to a public address
    for check_url and to a private one for the connection (DNS rebinding) is refused."""

    def __init__(self, *args, guard: DestinationGuard, **kwargs) -> None:
        super().__init__(*args, **kwargs)
        self.guard = guard

    def connect(self) -> None:
        super().connect()
        _check_peer(self)


class _GuardedHTTPSConnection(http.client.HTTPSConnection):
    def __init__(self, *args, guard: DestinationGuard, **kwargs) -> None:
        super().__init__(*args, **kwargs)
        self.guard = guard

    def connect(self) -> None:
        super().connect()
        _check_peer(self)


def _check_peer(connection) -> None:
    try:
        connection.guard.check_address(connection.sock.getpeername()[0])
    except DestinationRefused:
        connection.close()
        raise


class _GuardedHTTPHandler(urllib.request.HTTPHandler):
    def __init__(self, guard: DestinationGuard) -> None:
        super().__init__()
        self.guard = guard

    def http_open(self, req):
        return self.do_open(functools.partial(_GuardedHTTPConnection, guard=self.guard), req)


class _GuardedHTTPSHandler(urllib.request.HTTPSHandler):
    def __init__(self, guard: DestinationGuard) -> None:
        super().__init__()
        self.guard = guard

    def https_open(self, req):
        return self.do_open(functools.partial(_GuardedHTTPSConnection, guard=self.guard), req, context=self._context)


class _GuardedRedirectHandler(urllib.request.HTTPRedirectHandler):
    max_redirections = MAX_REDIRECTS

    def __init__(self, guard: DestinationGuard) -> None:
        super().__init__()
        self.guard = guard

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        self.guard.check_url(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def guarded_opener(guard: DestinationGuard) -> urllib.request.OpenerDirector:
    """urllib opener without proxy (a proxy would hide the destination) whose URL, redirects and connected
    addresses go through `guard`."""
    return urllib.request.build_opener(urllib.request.ProxyHandler({}), _GuardedHTTPHandler(guard),
                                       _GuardedHTTPSHandler(guard), _GuardedRedirectHandler(guard))


class _TextExtractor(HTMLParser):
    """Visible text of an HTML page, plus the JSON-LD blocks (GTIN and reference often live there)."""

    SKIPPED = {"script", "style", "noscript", "template", "svg", "head"}
    BLOCKS = {"p", "div", "li", "tr", "br", "h1", "h2", "h3", "h4", "h5", "h6", "section", "article", "dt", "dd",
              "table", "ul", "ol", "header", "footer", "main", "aside", "nav", "title"}

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.parts: list[str] = []
        self.skip = 0
        self.json_ld = False

    def handle_starttag(self, tag, attrs):
        if tag == "script" and dict(attrs).get("type", "").lower() == "application/ld+json":
            self.json_ld = True
        elif tag in self.SKIPPED:
            self.skip += 1
        if tag in {"td", "th"}:
            self.parts.append(" | ")
        elif tag in self.BLOCKS:
            self.parts.append("\n")

    def handle_endtag(self, tag):
        if tag == "script" and self.json_ld:
            self.json_ld = False
        elif tag in self.SKIPPED and self.skip:
            self.skip -= 1
        if tag in self.BLOCKS:
            self.parts.append("\n")

    def handle_data(self, data):
        if self.json_ld or not self.skip:
            self.parts.append(data)


def html_to_text(html: str) -> str:
    parser = _TextExtractor()
    parser.feed(html)
    parser.close()
    text = "".join(parser.parts)
    return "\n".join(line.strip() for line in text.splitlines() if line.strip())


def pdf_to_text(content: bytes) -> str:
    from pypdf import PdfReader  # pinned in requirements.txt

    reader = PdfReader(io.BytesIO(content))
    return "\n".join(page.extract_text() or "" for page in reader.pages)


@dataclass
class Snapshot:
    url: str
    status: str  # ok, refused, blocked, failed, empty
    method: str = "http"
    http_status: int | None = None
    final_url: str | None = None
    content_type: str | None = None
    fetched_at: str = ""
    text: str = ""
    sha256: str = ""
    error: str | None = None
    normalized: str = field(default="", repr=False)

    def meta(self, file_name: str | None) -> dict:
        return {"url": self.url, "status": self.status, "method": self.method, "httpStatus": self.http_status,
                "finalUrl": self.final_url, "contentType": self.content_type, "fetchedAt": self.fetched_at,
                "sha256": self.sha256, "chars": len(self.text), "file": file_name, "error": self.error}


def _refused(snapshot: Snapshot, error: DestinationRefused) -> Snapshot:
    snapshot.status = "refused"
    snapshot.error = f"destination refused: {error}"[:300]
    return snapshot


def http_fetch(url: str, guard: DestinationGuard = PUBLIC_DESTINATIONS) -> Snapshot:
    snapshot = Snapshot(url=url, status="failed", fetched_at=_now())
    try:
        guard.check_url(url)
    except DestinationRefused as error:
        return _refused(snapshot, error)
    except OSError as error:
        snapshot.error = f"{type(error).__name__}: {error}"[:300]
        return snapshot
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept-Language": "fr-FR,fr;q=0.9,en;q=0.8"})
    try:
        with guarded_opener(guard).open(request, timeout=TIMEOUT_SECONDS) as response:
            content = response.read(MAX_BYTES + 1)
            snapshot.http_status = response.status
            snapshot.final_url = response.geturl()
            snapshot.content_type = response.headers.get_content_type()
            charset = response.headers.get_content_charset() or "utf-8"
    except DestinationRefused as error:
        return _refused(snapshot, error)
    except urllib.error.HTTPError as error:
        snapshot.http_status = error.code
        snapshot.status = "blocked" if error.code in {401, 403, 429} else "failed"
        snapshot.error = f"HTTP {error.code}"
        return snapshot
    except (urllib.error.URLError, TimeoutError, OSError, ValueError) as error:
        snapshot.error = f"{type(error).__name__}: {error}"[:300]
        return snapshot
    if len(content) > MAX_BYTES:
        snapshot.error = "too large"
        return snapshot
    try:
        if snapshot.content_type == "application/pdf" or content[:5] == b"%PDF-":
            text = pdf_to_text(content)
        elif snapshot.content_type in {"text/html", "application/xhtml+xml"}:
            text = html_to_text(content.decode(charset, errors="replace"))
        elif snapshot.content_type.startswith("text/") or snapshot.content_type.endswith("json"):
            text = content.decode(charset, errors="replace")
        else:
            snapshot.error = f"unsupported content type {snapshot.content_type}"
            return snapshot
    except Exception as error:  # a broken PDF or page must reject its values, not stop the batch
        snapshot.error = f"{type(error).__name__}: {error}"[:300]
        return snapshot
    snapshot.text = text
    snapshot.status = "ok" if len(text.strip()) >= MIN_PAGE_CHARS else "empty"
    return snapshot


def playwright_fetch(url: str, guard: DestinationGuard = PUBLIC_DESTINATIONS,
                     proxy: str | None = None) -> Snapshot | None:
    """Rendered text of a page with a headless Chromium; None if Playwright is not installed.

    Every request of the page (document, sub-resources, iframes) goes through a route that checks it with `guard`
    and follows its redirects itself: Chromium does not route the hops of a redirect, so each hop is fetched by
    route.fetch(max_redirects=0) after its own check. Service workers and WebSockets are blocked. `proxy` (the
    launcher's egress proxy, isolation.EgressProxy) also checks the address actually connected: the route only sees
    the name, which can resolve differently for Chromium (DNS rebinding)."""
    try:
        from playwright.sync_api import Error as PlaywrightError
        from playwright.sync_api import sync_playwright
    except ImportError:
        return None
    snapshot = Snapshot(url=url, status="failed", method="playwright", fetched_at=_now())
    try:
        guard.check_url(url)
    except DestinationRefused as error:
        return _refused(snapshot, error)
    except OSError as error:
        snapshot.error = f"{type(error).__name__}: {error}"[:300]
        return snapshot
    document = {"refused": None, "finalUrl": url}

    def route_request(route) -> None:
        target = route.request.url
        try:
            # A service worker request has no frame (and is blocked anyway): request.frame raises.
            is_document = route.request.is_navigation_request() and route.request.frame.parent_frame is None
            for _ in range(MAX_REDIRECTS + 1):
                try:
                    guard.check_url(target)
                except (DestinationRefused, OSError) as error:
                    if is_document and isinstance(error, DestinationRefused):
                        document["refused"] = DestinationRefused(f"{target}: {error}")
                    route.abort("blockedbyclient")
                    return
                response = route.fetch(url=target, max_redirects=0, timeout=TIMEOUT_SECONDS * 1000)
                location = response.headers.get("location")
                if response.status in REDIRECT_CODES and location:
                    target = urllib.parse.urljoin(target, location)
                    continue
                if is_document:
                    document["finalUrl"] = target
                route.fulfill(response=response)
                return
            route.abort("blockedbyclient")
        except PlaywrightError:
            with contextlib.suppress(PlaywrightError):
                route.abort("failed")

    try:
        with sync_playwright() as playwright:
            # Playwright adds <-loopback> to the bypass list: loopback requests go through the proxy too.
            browser = playwright.chromium.launch(headless=True, proxy={"server": proxy} if proxy else None)
            try:
                context = browser.new_context(user_agent=USER_AGENT, locale="fr-FR", service_workers="block")
                context.route("**/*", route_request)
                context.route_web_socket(re.compile(".*"), lambda web_socket: None)  # never connected to a server
                page = context.new_page()
                try:
                    response = page.goto(url, wait_until="networkidle", timeout=TIMEOUT_SECONDS * 1500)
                except PlaywrightError:
                    if document["refused"] is not None:
                        return _refused(snapshot, document["refused"])
                    raise
                if document["refused"] is not None:
                    return _refused(snapshot, document["refused"])
                snapshot.http_status = response.status if response else None
                snapshot.final_url = document["finalUrl"]
                snapshot.content_type = "text/html"
                if snapshot.http_status in {401, 403, 429}:
                    snapshot.status = "blocked"
                    snapshot.error = f"HTTP {snapshot.http_status}"
                    return snapshot
                snapshot.text = html_to_text(page.content())
            finally:
                browser.close()
    except Exception as error:  # Playwright timeouts and crashes reject the page's values
        snapshot.error = f"{type(error).__name__}: {error}"[:300]
        return snapshot
    snapshot.status = "ok" if len(snapshot.text.strip()) >= MIN_PAGE_CHARS else "empty"
    return snapshot


class PageStore:
    """Downloads each cited URL once, politely (one request per host per HOST_DELAY_SECONDS), and writes the
    snapshots: <dir>/<sha256(url)[:16]>.txt and .json (-rendered for the Playwright version). `fetch` and `fallback`
    replace the HTTP and Playwright downloads in tests; by default both go through `guard`, and Playwright through
    `proxy` if given."""

    def __init__(self, directory: Path, fetch=None, fallback=playwright_fetch,
                 host_delay: float = HOST_DELAY_SECONDS, guard: DestinationGuard = PUBLIC_DESTINATIONS,
                 proxy: str | None = None) -> None:
        self.directory = Path(directory)
        self.fetch = fetch or functools.partial(http_fetch, guard=guard)
        self.fallback = (functools.partial(playwright_fetch, guard=guard, proxy=proxy) if fallback is playwright_fetch
                         else fallback)
        self.host_delay = host_delay
        self.pages: dict[str, Snapshot] = {}
        self.rendered_pages: dict[str, Snapshot | None] = {}
        self.last_hit: dict[str, float] = {}

    def get(self, url: str) -> Snapshot:
        if url not in self.pages:
            self._wait(url)
            snapshot = self.fetch(url)
            if snapshot.status in {"empty", "failed"} and snapshot.http_status in {None, 200}:
                rendered = self.rendered(url)
                if rendered is not None:
                    rendered.error = rendered.error or f"http fallback: {snapshot.error or snapshot.status}"
                    snapshot = rendered
            self.pages[url] = self._save(snapshot, "")
        return self.pages[url]

    def rendered(self, url: str) -> Snapshot | None:
        """Playwright version of the page (once per URL), None if Playwright is not installed. Also used when a quote
        is not in the HTTP text: specification tables are often loaded by JavaScript."""
        if url not in self.rendered_pages:
            snapshot = None
            if self.fallback:
                self._wait(url)
                snapshot = self.fallback(url)
            self.rendered_pages[url] = self._save(snapshot, "-rendered") if snapshot is not None else None
        return self.rendered_pages[url]

    def _wait(self, url: str) -> None:
        host = urllib.parse.urlsplit(url).netloc
        elapsed = time.monotonic() - self.last_hit.get(host, -1e9)
        if elapsed < self.host_delay:
            time.sleep(self.host_delay - elapsed)
        self.last_hit[host] = time.monotonic()

    def _save(self, snapshot: Snapshot, suffix: str) -> Snapshot:
        if snapshot.normalized:
            return snapshot  # already saved (rendered page reused as the fallback)
        snapshot.sha256 = hashlib.sha256(snapshot.text.encode("utf-8")).hexdigest() if snapshot.text else ""
        snapshot.normalized = normalize(snapshot.text)
        self.directory.mkdir(parents=True, exist_ok=True)
        name = hashlib.sha256(snapshot.url.encode("utf-8")).hexdigest()[:16] + suffix
        file_name = None
        if snapshot.text:
            file_name = f"{name}.txt"
            (self.directory / file_name).write_text(snapshot.text, encoding="utf-8")
        (self.directory / f"{name}.json").write_text(json.dumps(snapshot.meta(file_name), ensure_ascii=False, indent=2),
                                                     encoding="utf-8")
        return snapshot


def check_value(parameter: Parameter, item: dict, gtin: str, page: Snapshot) -> tuple[str | None, dict | None]:
    """(motif, normalised value) for one value proposed by the agent: motif None means the value is kept."""
    if page.status == "refused":
        return "fetch_refused", None
    if page.status == "blocked":
        return "fetch_blocked", None
    if page.status == "failed":
        return "fetch_failed", None
    if page.status == "empty":
        return "page_empty", None
    quote = normalize(item["quote"])
    if len(quote) < MIN_QUOTE_CHARS or quote == normalize(item["value"]):
        return "quote_too_short", None
    if quote not in page.normalized:
        return "quote_not_on_page", None
    if not value_in_quote(item["value"], item["quote"], parameter.type):
        return "value_not_in_quote", None
    proof = item["identityProof"]
    if proof["type"] == "GTIN" and gtin_digits(proof["text"]) != gtin_digits(gtin):
        return "identity_gtin_mismatch", None
    if proof["type"] == "GTIN":
        on_page = any(gtin_digits(code) == gtin_digits(gtin) for code in re.findall(r"[0-9]{8,14}", page.text))
        if not on_page and normalize(proof["text"]) not in page.normalized:
            return "identity_not_on_page", None
    elif normalize(proof["text"]) not in page.normalized:
        return "identity_not_on_page", None
    if item["scope"] not in parameter.scopes:
        return "scope_not_admitted", None
    return _normalized_value(parameter, item)


def _normalized_value(parameter: Parameter, item: dict) -> tuple[str | None, dict | None]:
    if parameter.type == "boolean":
        word = normalize(item["value"])
        if word not in {"true", "false"}:
            return "value_unparseable", None
        return None, {"value": word == "true"}
    if parameter.type == "text":
        return None, {"value": item["value"].strip()}
    factor = parameter.units.get(normalize_unit(item["unit"]))
    if factor is None:
        return "unit_not_admitted", None
    number = parse_number(item["value"])
    if number is None:
        return "value_unparseable", None
    return None, {"value": str((number * factor).normalize()), "unit": parameter.unit}


def control(sheet: Sheet, gtin: str, output: dict, store: PageStore) -> dict:
    """Controlled record of one agent output: every value marked kept or rejected with its motif and snapshot."""
    parameters = {}
    rejections: dict[str, int] = {}
    for parameter in sheet.parameters:
        entry = output["parameters"][parameter.key]
        values = []
        for item in entry["values"]:
            page = store.get(item["url"])
            motif, normalized = check_value(parameter, item, gtin, page)
            if motif in RENDER_RETRY and page.method == "http":
                rendered = store.rendered(item["url"])
                if rendered is not None and rendered.status == "ok":
                    page = rendered
                    motif, normalized = check_value(parameter, item, gtin, page)
            if motif:
                rejections[motif] = rejections.get(motif, 0) + 1
            values.append({**item, "status": "rejected" if motif else "kept", "motif": motif,
                           "normalized": normalized,
                           "snapshot": {"sha256": page.sha256, "fetchedAt": page.fetched_at, "method": page.method,
                                        "httpStatus": page.http_status}})
        kept = [v["normalized"]["value"] for v in values if v["status"] == "kept"]
        parameters[parameter.key] = {
            "level": parameter.level,
            "notFound": entry["notFound"],
            "kept": len(kept),
            "conflict": len({json.dumps(v) for v in kept}) > 1,
            "values": values,
        }
    return {"parameters": parameters, "derived": derive(sheet, parameters), "rejections": rejections}


def derive(sheet: Sheet, parameters: dict) -> dict:
    """Values computed by the code from kept values (never by the agent). Only mAh x V / 1000 -> Wh for now."""
    derived = {}
    for rule in sheet.derived:
        if rule["rule"] != "mah_volt_to_wh" or parameters[rule["key"]]["kept"]:
            continue
        inputs = [parameters[key] for key in rule["inputs"]]
        if any(p["kept"] != 1 for p in inputs):
            continue  # missing or conflicting input: nothing derived
        charge, voltage = (Decimal(next(v["normalized"]["value"] for v in p["values"] if v["status"] == "kept"))
                           for p in inputs)
        derived[rule["key"]] = {"value": str((charge * voltage / 1000).normalize()), "unit": "Wh",
                                "rule": rule["rule"], "inputs": rule["inputs"]}
    return derived


def _now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")
