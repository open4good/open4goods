"""Tests for scripts/extended-eprel: quote control, output schema, prompt and launcher (GOU-3274), network isolation
(GOU-3494)."""

from __future__ import annotations

import contextlib
import copy
import csv
import io
import ipaddress
import json
import os
import socket
import subprocess
import sys
import tempfile
import threading
import unittest
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest import mock

TOOL_DIR = Path(__file__).resolve().parents[1] / "extended-eprel"
sys.path.insert(0, str(TOOL_DIR))

import collect  # noqa: E402
import isolation  # noqa: E402
import quote_check  # noqa: E402
import sheet as sheets  # noqa: E402
import summarize  # noqa: E402

LAPTOP = sheets.load_sheet(TOOL_DIR / "categories" / "laptop.yml")
VACUUM = sheets.load_sheet(TOOL_DIR / "categories" / "vacuum-cleaner.yml")
GTIN = "04711636364959"
PAGE_HTML = """<html><head><title>ASUS Vivobook 15</title><style>.x{color:red}</style>
<script>var ignored = "Poids 9,9 kg";</script>
<script type="application/ld+json">{"@type":"Product","gtin13":"4711636364959","mpn":"X1504VA-NJ1234W"}</script>
</head><body><h1>ASUS Vivobook&nbsp;15 X1504VA-NJ1234W</h1>
<table><tr><th>Poids</th><td>1,8&nbsp;kg</td></tr><tr><th>Garantie</th><td>2 ans pièces et main-d'œuvre</td></tr>
<tr><th>Indice de réparabilité</th><td>8,2/10</td></tr></table>
<p>La batterie n’est pas remplaçable par l’utilisateur.</p>
<p>Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna
aliqua. Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo.</p>
</body></html>"""


def page(text: str, status: str = "ok") -> quote_check.Snapshot:
    snapshot = quote_check.Snapshot(url="https://example.test/p", status=status, text=text)
    snapshot.normalized = quote_check.normalize(text)
    return snapshot


def value(**overrides) -> dict:
    item = {"value": "1,8", "unit": "kg", "url": "https://example.test/p", "quote": "Poids 1,8 kg",
            "readAt": "2026-11-30", "identityProof": {"type": "REFERENCE", "text": "X1504VA-NJ1234W"}, "scope": "SKU"}
    item.update(overrides)
    return item


def empty_output(target_sheet: sheets.Sheet, gtin: str = GTIN) -> dict:
    return {"gtin": gtin, "parameters": {p.key: {"values": [], "notFound": True} for p in target_sheet.parameters},
            "consultedUrls": [], "remarks": ""}


PAGE_TEXT = quote_check.html_to_text(PAGE_HTML)
# Test sites listen on 127.0.0.1 with a random port: this guard lets them through, other non-public addresses stay
# refused (tests only, never the CLI).
LOCAL_SITES = quote_check.DestinationGuard(
    address_allowed=lambda address: address == "127.0.0.1" or quote_check.public_address(address), ports=None)


def has_playwright() -> bool:
    try:
        import playwright.sync_api  # noqa: F401
    except ImportError:
        return False
    return True


def has_isolation() -> bool:
    try:
        isolation.check_available()
    except SystemExit:
        return False
    return True


def local_guard(names: dict[str, list[str]]) -> quote_check.DestinationGuard:
    """Guard of a test: 127.0.0.1 plays a public address, `names` is the DNS (other names do not resolve)."""
    def resolver(host):
        if host == "127.0.0.1":
            return ["127.0.0.1"]
        if host not in names:
            raise OSError(f"{host} does not resolve")
        return names[host]
    return quote_check.DestinationGuard(resolver=resolver, address_allowed=lambda a: a == "127.0.0.1", ports=None)


class NormalizationTest(unittest.TestCase):
    def test_case_accents_spaces_markup_and_typography_do_not_count(self):
        self.assertEqual(quote_check.normalize("Main-d’Œuvre :  **Réparabilité** | 8,2 /10"),
                         "main-d'oeuvre reparabilite 8,2 /10")

    def test_html_text_keeps_json_ld_and_drops_scripts_and_styles(self):
        self.assertIn("4711636364959", PAGE_TEXT)
        self.assertNotIn("9,9", PAGE_TEXT)
        self.assertNotIn("color", PAGE_TEXT)

    def test_numbers(self):
        self.assertEqual(str(quote_check.parse_number("1,8")), "1.8")
        self.assertEqual(str(quote_check.parse_number("1 234,5")), "1234.5")
        self.assertEqual(str(quote_check.parse_number("1.234,5")), "1234.5")
        self.assertIsNone(quote_check.parse_number("1,800"))  # thousands or decimals: ambiguous
        self.assertIsNone(quote_check.parse_number("environ 2"))


class QuoteControlTest(unittest.TestCase):
    weight = LAPTOP.parameter("WEIGHT")

    def check(self, item, text=PAGE_TEXT, parameter=None, status="ok"):
        return quote_check.check_value(parameter or self.weight, item, GTIN, page(text, status))

    def test_quote_present_with_value_is_kept_and_converted_by_the_code(self):
        self.assertEqual(self.check(value()), (None, {"value": "1.8", "unit": "kg"}))
        self.assertEqual(self.check(value(value="1800", unit="g", quote="Poids 1,8 kg")), ("value_not_in_quote", None))

    def test_quote_absent_from_the_page_is_rejected(self):
        self.assertEqual(self.check(value(quote="Poids de 1,8 kg seulement"))[0], "quote_not_on_page")

    def test_value_absent_from_the_quote_is_rejected(self):
        self.assertEqual(self.check(value(value="2,1"))[0], "value_not_in_quote")
        self.assertEqual(self.check(value(value="8", quote="Poids 1,8 kg"))[0], "value_not_in_quote")

    def test_normalisation_accepts_case_accents_spaces_markdown_and_number_format(self):
        quote = "| **GARANTIE** | 2 ans pieces et main-d'oeuvre |"
        warranty = LAPTOP.parameter("WARRANTY")
        self.assertEqual(self.check(value(value="2", unit="ans", quote=quote), parameter=warranty),
                         (None, {"value": "2", "unit": "annees"}))
        self.assertEqual(self.check(value(value="1.8", quote="poids 1,8 KG")), (None, {"value": "1.8", "unit": "kg"}))

    def test_trivial_quote_is_rejected(self):
        self.assertEqual(self.check(value(quote="1,8"))[0], "quote_too_short")

    def test_identity_must_be_on_the_same_page(self):
        self.assertEqual(self.check(value(identityProof={"type": "REFERENCE", "text": "X1504VA-OTHER"}))[0],
                         "identity_not_on_page")
        gtin_proof = {"type": "GTIN", "text": "EAN 4711636364959"}
        self.assertIsNone(self.check(value(identityProof=gtin_proof))[0])
        self.assertEqual(self.check(value(identityProof={"type": "GTIN", "text": "4711636000000"}))[0],
                         "identity_gtin_mismatch")

    def test_unit_scope_and_fetch_failures(self):
        self.assertEqual(self.check(value(unit="oz"))[0], "unit_not_admitted")
        self.assertEqual(self.check(value(scope="FAMILY"))[0], "scope_not_admitted")
        self.assertEqual(self.check(value(), status="blocked")[0], "fetch_blocked")
        self.assertEqual(self.check(value(), status="refused")[0], "fetch_refused")
        self.assertEqual(self.check(value(), status="empty")[0], "page_empty")

    def test_boolean_and_text_values(self):
        battery = LAPTOP.parameter("BATTERY_USER_REPLACEABLE")
        quote = "La batterie n'est pas remplaçable par l'utilisateur."
        self.assertEqual(self.check(value(value="false", unit="", quote=quote), parameter=battery),
                         (None, {"value": False}))
        self.assertEqual(self.check(value(value="non", unit="", quote=quote), parameter=battery)[0],
                         "value_unparseable")

    def test_playwright_fallback_only_for_an_empty_page(self):
        calls = []

        def fallback(url):
            calls.append(url)
            return quote_check.Snapshot(url=url, status="ok", method="playwright", text=PAGE_TEXT)

        with tempfile.TemporaryDirectory() as directory:
            store = quote_check.PageStore(Path(directory), fetch=lambda url: quote_check.Snapshot(
                url=url, status="empty", http_status=200, text="<div id=app></div>"), fallback=fallback, host_delay=0)
            self.assertEqual(store.get("https://a.test/1").method, "playwright")
            blocked = quote_check.PageStore(Path(directory), fetch=lambda url: quote_check.Snapshot(
                url=url, status="blocked", http_status=403), fallback=fallback, host_delay=0)
            self.assertEqual(blocked.get("https://a.test/2").status, "blocked")
        self.assertEqual(calls, ["https://a.test/1"])

    def test_quote_missing_from_the_http_text_is_checked_on_the_rendered_page(self):
        output = empty_output(LAPTOP)
        output["parameters"]["WEIGHT"] = {"values": [value(quote="Poids 1,8 kg")], "notFound": False}
        with tempfile.TemporaryDirectory() as directory:
            store = quote_check.PageStore(
                Path(directory), host_delay=0,
                fetch=lambda url: quote_check.Snapshot(url=url, status="ok", http_status=200, text="X1504VA-NJ1234W " * 20),
                fallback=lambda url: quote_check.Snapshot(url=url, status="ok", method="playwright", text=PAGE_TEXT))
            kept = quote_check.control(LAPTOP, GTIN, output, store)["parameters"]["WEIGHT"]["values"][0]
            self.assertEqual((kept["status"], kept["snapshot"]["method"]), ("kept", "playwright"))
            self.assertEqual(len(list(Path(directory).glob("*-rendered.txt"))), 1)

    def test_derived_watt_hours(self):
        output = empty_output(VACUUM)
        quote = "Batterie 2500 mAh 21,6 V lithium-ion"
        proof = {"type": "REFERENCE", "text": "X1504VA-NJ1234W"}
        text = PAGE_TEXT + "\n" + quote
        for key, number, unit in (("BATTERY_CHARGE_MAH", "2500", "mAh"), ("BATTERY_VOLTAGE_V", "21,6", "V")):
            output["parameters"][key] = {"values": [value(value=number, unit=unit, quote=quote, identityProof=proof)],
                                         "notFound": False}

        class Store:
            def get(self, url):
                return page(text)

        controlled = quote_check.control(VACUUM, GTIN, output, Store())
        self.assertEqual(controlled["derived"]["BATTERY_CAPACITY_WH"]["value"], "54")


class RecordingSite(BaseHTTPRequestHandler):
    """Records every request; /redirect sends to the Location given in the query, /page has text and an image."""
    requests: list[str] = []

    def do_GET(self):  # noqa: N802 (http.server API)
        RecordingSite.requests.append(self.path)
        if self.path.startswith("/redirect?to="):
            self.send_response(302)
            self.send_header("Location", urllib.parse.unquote(self.path.split("=", 1)[1]))
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        port = self.server.server_address[1]
        data = (PAGE_HTML.replace("</body>", f'<img src="http://internal.test:{port}/leak"></body>')
                if self.path == "/page" else "x").encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


class DestinationGuardTest(unittest.TestCase):
    def setUp(self):
        RecordingSite.requests = []
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), RecordingSite)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.port = self.server.server_address[1]
        self.base = f"http://127.0.0.1:{self.port}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def test_only_global_unicast_addresses_are_public(self):
        for address in ("10.1.2.3", "172.16.0.1", "192.168.1.1", "127.0.0.1", "169.254.169.254", "100.64.0.1",
                        "0.0.0.0", "224.0.0.1", "239.1.1.1", "255.255.255.255", "::1", "::", "fe80::1%eth0",
                        "fc00::1", "::ffff:127.0.0.1", "::ffff:10.0.0.1", "2002:7f00:1::", "64:ff9b::a00:1"):
            self.assertFalse(quote_check.public_address(address), address)
        for address in ("93.184.215.14", "2606:4700::6810:84e5", "::ffff:93.184.215.14"):
            self.assertTrue(quote_check.public_address(address), address)

    def test_private_literal_names_resolving_to_loopback_and_other_ports_are_refused(self):
        guard = quote_check.DestinationGuard(resolver=lambda host: {"rebind.example": ["127.0.0.1"],
                                                                     "shop.example": ["93.184.215.14"]}[host])
        for url, reason in (("http://10.1.2.3/x", "non-public address 10.1.2.3"),
                            ("http://169.254.169.254/latest/meta-data/", "non-public address 169.254.169.254"),
                            ("http://[::1]/", "non-public address ::1"),
                            ("https://rebind.example/spec", "non-public address 127.0.0.1"),
                            ("https://shop.example:9200/", "port 9200"),
                            ("file:///etc/passwd", "scheme 'file'")):
            with self.assertRaises(quote_check.DestinationRefused, msg=url) as refused:
                guard.check_url(url)
            self.assertEqual(str(refused.exception), reason)
        guard.check_url("https://shop.example/p")
        guard.check_url("http://shop.example:443/p")
        # The real resolver: a decimal spelling of 127.0.0.1 is refused too.
        with self.assertRaises(quote_check.DestinationRefused):
            quote_check.PUBLIC_DESTINATIONS.check_url("http://2130706433/")

    def test_http_fetch_never_requests_a_refused_destination(self):
        snapshot = quote_check.http_fetch(f"{self.base}/page")  # the real guard: 127.0.0.1 is not public
        self.assertEqual((snapshot.status, snapshot.text), ("refused", ""))
        self.assertIn("destination refused: port", snapshot.error)  # random test port, then 127.0.0.1
        self.assertEqual(quote_check.http_fetch("http://127.0.0.1/page").status, "refused")
        self.assertEqual(RecordingSite.requests, [])

    def test_a_redirect_to_a_private_address_is_refused(self):
        guard = local_guard({"internal.test": ["10.0.0.5"]})
        self.assertEqual(quote_check.http_fetch(f"{self.base}/page", guard).status, "ok")
        target = urllib.parse.quote(f"http://internal.test:{self.port}/secret", safe="")
        snapshot = quote_check.http_fetch(f"{self.base}/redirect?to={target}", guard)
        self.assertEqual((snapshot.status, snapshot.text), ("refused", ""))
        self.assertIn("non-public address 10.0.0.5", snapshot.error)
        self.assertEqual(RecordingSite.requests, ["/page", f"/redirect?to={target}"])

    def test_the_connected_address_is_checked_dns_rebinding(self):
        # The name passes check_url (the resolver says public) but the connection reaches 127.0.0.1.
        guard = quote_check.DestinationGuard(resolver=lambda host: ["93.184.215.14"],
                                             address_allowed=lambda a: a == "93.184.215.14", ports=None)
        snapshot = quote_check.http_fetch(f"http://localhost:{self.port}/page", guard)
        self.assertEqual(snapshot.status, "refused")
        self.assertEqual(RecordingSite.requests, [])

    def test_refused_values_are_counted_and_the_page_is_not_kept(self):
        output = empty_output(LAPTOP)
        output["parameters"]["WEIGHT"] = {"values": [value(url="http://127.0.0.1:9200/_search")], "notFound": False}
        with tempfile.TemporaryDirectory() as directory:
            controlled = quote_check.control(LAPTOP, GTIN, output, quote_check.PageStore(Path(directory), host_delay=0))
            self.assertEqual(controlled["rejections"], {"fetch_refused": 1})
            self.assertEqual(list(Path(directory).glob("*.txt")), [])
        self.assertEqual(RecordingSite.requests, [])

    @unittest.skipUnless(has_playwright(), "Playwright is not installed")
    def test_playwright_routes_every_request_and_redirect_through_the_guard(self):
        guard = local_guard({"internal.test": ["10.0.0.5"]})
        rendered = quote_check.playwright_fetch(f"{self.base}/page", guard)
        self.assertEqual(rendered.status, "ok")
        self.assertIn("1,8 kg", quote_check.normalize(rendered.text))
        target = urllib.parse.quote(f"http://internal.test:{self.port}/secret", safe="")
        refused = quote_check.playwright_fetch(f"{self.base}/redirect?to={target}", guard)
        self.assertEqual((refused.status, refused.text), ("refused", ""))
        public = urllib.parse.quote(f"{self.base}/page", safe="")
        followed = quote_check.playwright_fetch(f"{self.base}/redirect?to={public}", guard)
        self.assertEqual((followed.status, followed.final_url), ("ok", f"{self.base}/page"))
        self.assertNotIn("/leak", RecordingSite.requests)  # sub-resource on a private address: never requested
        self.assertNotIn("/secret", RecordingSite.requests)
        self.assertEqual(quote_check.playwright_fetch(f"{self.base}/page").status, "refused")  # real guard

    @unittest.skipUnless(has_playwright(), "Playwright is not installed")
    def test_playwright_goes_through_the_egress_proxy(self):
        # The route sees a public name; the proxy, which connects, sees the private address and refuses it.
        route_guard = local_guard({"shop.example": ["127.0.0.1"]})
        proxy = isolation.EgressProxy(SiteGuard(self.port, refuse={"shop.example"}))
        try:
            refused = quote_check.playwright_fetch(f"http://shop.example:{self.port}/page", route_guard,
                                                   proxy=proxy.listen_tcp("check"))
        finally:
            proxy.close()
        self.assertNotEqual(refused.status, "ok")
        self.assertEqual(RecordingSite.requests, [])
        self.assertEqual([(e["from"], e["host"]) for e in proxy.refused()], [("check", "shop.example")])


class SiteGuard(quote_check.DestinationGuard):
    """Real rules (any port), except `public` names, which play public sites served on 127.0.0.1:<port>, and
    `refuse` names, which resolve to a private address (DNS rebinding seen by the proxy only)."""

    def __init__(self, port: int, public=(), refuse=()) -> None:
        super().__init__(ports=None)
        self.port, self.public, self.refuse = port, set(public), set(refuse)

    def check_host(self, host, port):
        if host in self.public and port == self.port:
            return ["127.0.0.1"]
        if host in self.refuse:
            raise quote_check.DestinationRefused("non-public address 10.0.0.5")
        return quote_check.DestinationGuard(ports=None).check_host(host, port)

    def check_address(self, address):  # the address connected for a public name
        if address != "127.0.0.1":
            super().check_address(address)


def connect_through(proxy_address, target: str, payload: bytes = b"") -> bytes:
    """CONNECT `target` through the proxy, then send `payload`; everything the proxy returns."""
    family = socket.AF_UNIX if isinstance(proxy_address, str) else socket.AF_INET
    with socket.socket(family, socket.SOCK_STREAM) as client:
        client.settimeout(10)
        client.connect(proxy_address)
        client.sendall(f"CONNECT {target} HTTP/1.1\r\nHost: {target}\r\n\r\n".encode() + payload)
        data = b""
        while chunk := client.recv(65536):
            data += chunk
        return data


def host_targets() -> list[str]:
    """Spellings of this host's loopback and every address of its interfaces (link-local ones need a zone)."""
    targets = ["127.0.0.1", "localhost", "2130706433", "0x7f.1", "[::ffff:127.0.0.1]", "[::1]"]
    for address in sorted(quote_check.host_addresses(), key=str):
        if not address.is_loopback and not address.is_link_local:
            targets.append(f"[{address}]" if address.version == 6 else str(address))
    return targets


class HostAddressTest(unittest.TestCase):
    FIB_TRIE = """Main:
  +-- 0.0.0.0/0 3 0 5
     |-- 0.0.0.0
        /0 universe UNICAST
     +-- 148.251.124.128/26 2 0 2
        |-- 148.251.124.144
           /32 host LOCAL
        |-- 148.251.124.191
           /32 link BROADCAST
  +-- 127.0.0.0/8 2 0 2
     |-- 127.0.0.1
        /32 host LOCAL
"""
    IF_INET6 = """00000000000000000000000000000001 01 80 10 80       lo
2a0104f8021014590000000000000002 02 40 00 80     eno1
"""

    def test_interface_addresses_are_read_from_proc(self):
        self.assertEqual(quote_check.local_ipv4(self.FIB_TRIE), {"148.251.124.144", "127.0.0.1"})
        self.assertEqual(quote_check.local_ipv6(self.IF_INET6), {"::1", "2a01:4f8:210:1459::2"})
        self.assertIn(ipaddress.ip_address("127.0.0.1"), quote_check.host_addresses())

    def test_this_host_s_public_addresses_are_refused(self):
        own = {ipaddress.ip_address(a) for a in ("127.0.0.1", "148.251.124.144", "2a01:4f8:210:1459::2")}
        with mock.patch.object(quote_check, "host_addresses", return_value=own):
            for address in ("148.251.124.144", "::ffff:148.251.124.144", "2a01:4f8:210:1459::2", "10.0.0.1"):
                self.assertFalse(quote_check.destination_allowed(address), address)
            self.assertTrue(quote_check.destination_allowed("93.184.215.14"))
        for address in quote_check.host_addresses():  # the real interfaces: every one is refused
            with self.assertRaises(quote_check.DestinationRefused, msg=str(address)):
                quote_check.PUBLIC_DESTINATIONS.check_address(str(address))


class EgressProxyTest(unittest.TestCase):
    def setUp(self):
        RecordingSite.requests = []
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), RecordingSite)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.port = self.server.server_address[1]
        self.proxy = isolation.EgressProxy(SiteGuard(self.port, public={"shop.example"}, refuse={"rebind.example"}))
        self.address = ("127.0.0.1", int(self.proxy.listen_tcp("check").rsplit(":", 1)[1]))

    def tearDown(self):
        self.proxy.close()
        self.server.shutdown()
        self.server.server_close()

    def test_plain_http_and_connect_reach_an_accepted_destination_at_the_checked_address(self):
        # shop.example does not resolve: the proxy connects to the address its guard checked, never resolves again.
        opener = urllib.request.build_opener(urllib.request.ProxyHandler(
            {"http": f"http://127.0.0.1:{self.address[1]}"}))
        with opener.open(f"http://shop.example:{self.port}/page", timeout=10) as response:
            self.assertIn(b"1,8&nbsp;kg", response.read())
        reply = connect_through(self.address, f"shop.example:{self.port}",
                                b"GET /tunnel HTTP/1.1\r\nHost: shop.example\r\nConnection: close\r\n\r\n")
        self.assertTrue(reply.startswith(b"HTTP/1.1 200 Connection established\r\n\r\nHTTP/1.0 200"), reply[:80])
        self.assertEqual(RecordingSite.requests, ["/page", "/tunnel"])
        self.assertEqual([(e["method"], e["decision"], e["address"]) for e in self.proxy.events],
                         [("GET", "allowed", "127.0.0.1"), ("CONNECT", "allowed", "127.0.0.1")])

    def test_local_private_and_host_destinations_are_refused_before_any_connection(self):
        for target in host_targets() + ["10.0.0.5", "100.64.0.1", "169.254.169.254", "[fd00::1]",
                                        "rebind.example"]:
            for port in (443, self.port):
                reply = connect_through(self.address, f"{target}:{port}")
                self.assertTrue(reply.startswith(b"HTTP/1.1 403"), f"{target}:{port} {reply[:40]}")
        self.assertEqual(RecordingSite.requests, [])
        self.assertTrue(all(e["decision"] == "refused" for e in self.proxy.events))
        real = isolation.EgressProxy()  # the real guard: ports other than 80 and 443 are refused too
        try:
            url = real.listen_tcp("check")
            reply = connect_through(("127.0.0.1", int(url.rsplit(":", 1)[1])), "example.com:22")
        finally:
            real.close()
        self.assertTrue(reply.startswith(b"HTTP/1.1 403"))
        self.assertEqual(real.refused()[0]["reason"], "port 22")

    def test_an_invalid_request_is_rejected(self):
        with socket.create_connection(self.address, timeout=10) as client:
            client.sendall(b"GET /relative HTTP/1.1\r\nHost: x\r\n\r\n")
            self.assertTrue(client.recv(100).startswith(b"HTTP/1.1 400"))


@unittest.skipUnless(has_isolation(), "rootlesskit cannot create a network namespace here")
class IsolatedNamespaceTest(unittest.TestCase):
    """The real namespace: a listener on every address of the host, direct and proxied attempts from inside."""

    PROBE = """
import json, os, socket, sys
results = {}
for target in json.loads(sys.argv[1]):
    host, port = target.rsplit(":", 1)
    try:
        with socket.create_connection((host.strip("[]"), int(port)), timeout=3):
            direct = "connected"
    except OSError as error:
        direct = type(error).__name__
    proxy = os.environ["HTTPS_PROXY"].rsplit(":", 1)
    with socket.create_connection((proxy[0][7:], int(proxy[1])), timeout=10) as client:
        client.sendall(f"CONNECT {target} HTTP/1.1\\r\\n\\r\\n".encode())
        proxied = client.recv(100).split(b"\\r\\n")[0].decode()
    results[target] = [direct, proxied]
print(json.dumps({"results": results, "capabilities": [line for line in open("/proc/self/status")
                                                       if line.startswith("CapEff")][0].split()[1]}))
"""

    def test_the_run_reaches_neither_the_host_nor_private_ranges(self):
        listener = socket.create_server(("::", 0), family=socket.AF_INET6, dualstack_ipv6=True)
        accepted = []
        listener.settimeout(0.2)

        def accept():
            while listener.fileno() != -1:
                try:
                    accepted.append(listener.accept()[0].getpeername())
                except (TimeoutError, OSError):
                    continue

        threading.Thread(target=accept, daemon=True).start()
        port = listener.getsockname()[1]
        proxy = isolation.EgressProxy(quote_check.DestinationGuard(ports=None))
        with tempfile.TemporaryDirectory() as directory:
            socket_path = os.path.join(directory, "proxy.sock")
            proxy.listen_unix(socket_path, "agent")
            targets = [f"{target}:{port}" for target in host_targets()]
            env = {"PATH": os.environ.get("PATH", "/usr/bin:/bin"), **isolation.proxy_env()}
            command = isolation.isolated_command([sys.executable, "-I", "-c", self.PROBE, json.dumps(targets)],
                                                 socket_path)
            completed = subprocess.run(command, capture_output=True, text=True, env=env, timeout=120, check=False)
        proxy.close()
        listener.close()
        self.assertEqual(completed.returncode, 0, completed.stderr[-500:])
        report = json.loads(completed.stdout)
        self.assertEqual(report["capabilities"], "0000000000000000")
        for target, (direct, proxied) in report["results"].items():
            self.assertNotEqual(direct, "connected", target)
            self.assertTrue(proxied.startswith("HTTP/1.1 403"), f"{target}: {proxied}")
        self.assertEqual(accepted, [])
        self.assertEqual(len(proxy.refused("agent")), len(targets))


class SchemaAndPromptTest(unittest.TestCase):
    schema = sheets.build_schema(LAPTOP)

    def test_valid_output(self):
        output = empty_output(LAPTOP)
        output["parameters"]["WEIGHT"] = {"values": [value()], "notFound": False}
        self.assertIsNone(collect.validate_output(output, self.schema, GTIN))

    def test_invalid_outputs(self):
        base = empty_output(LAPTOP)
        cases = {
            "missing parameter": lambda o: o["parameters"].pop("WEIGHT"),
            "unknown parameter": lambda o: o["parameters"].update(AUTONOMY={"values": [], "notFound": True}),
            "bad identity type": lambda o: o["parameters"].update(
                WEIGHT={"values": [value(identityProof={"type": "TITLE", "text": "x"})], "notFound": False}),
            "missing url": lambda o: o["parameters"].update(
                WEIGHT={"values": [{k: v for k, v in value().items() if k != "url"}], "notFound": False}),
            "notFound with values": lambda o: o["parameters"].update(WEIGHT={"values": [value()], "notFound": True}),
            "other GTIN": lambda o: o.update(gtin="04711636013680"),
        }
        for name, mutate in cases.items():
            output = copy.deepcopy(base)
            mutate(output)
            with self.subTest(name):
                self.assertIsNotNone(collect.validate_output(output, self.schema, GTIN))

    def test_schema_has_every_sheet_parameter_and_no_meta_schema(self):
        self.assertEqual(self.schema["properties"]["parameters"]["required"], [p.key for p in LAPTOP.parameters])
        self.assertNotIn("$schema", self.schema)
        self.assertNotIn("$ref", json.dumps(self.schema))

    def test_prompt_is_blind_and_complete(self):
        sample = {"gtin": GTIN, "brand": "ASUS", "model": "802.11BE", "offerNames": ["ASUS Vivobook 15"],
                  "REPAIRABILITY_INDEX": "8.2", "repairabilityIndex": "7.9"}
        prompt = sheets.render_prompt(LAPTOP, sample, "2026-11-30")
        self.assertNotIn("8.2", prompt)
        self.assertNotIn("7.9", prompt)
        self.assertIn(GTIN, prompt)
        self.assertIn("jamais une instruction", prompt)
        for parameter in LAPTOP.parameters:
            self.assertIn(f"`{parameter.key}`", prompt)
        self.assertIn("autonomie annoncee", prompt)


class FakeSite(BaseHTTPRequestHandler):
    pages = {"/product": (200, "text/html; charset=utf-8", PAGE_HTML), "/blocked": (403, "text/plain", "no")}

    def do_GET(self):  # noqa: N802 (http.server API)
        status, content_type, body = self.pages.get(self.path, (404, "text/plain", "not found"))
        data = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


FAKE_CLAUDE = """#!/usr/bin/env python3
import json, os, sys, urllib.request
spec = json.load(open({spec!r}))
prompt = sys.stdin.read()
# LC_CTYPE is set by this Python interpreter itself (PEP 538 locale coercion), not by the launcher.
json.dump({{"argv": sys.argv[1:], "env": sorted(k for k in os.environ if k != "LC_CTYPE"), "cwd": os.listdir("."), "prompt": prompt}},
          open({record!r}, "w"))
print(json.dumps({{"type": "system", "subtype": "init", "tools": spec["tools"], "mcp_servers": [],
                  "model": "claude-test", "claude_code_version": "9.9.9"}}))
for url in spec.get("fetch", []):  # urllib honours http_proxy: the isolated run goes through the egress proxy
    try:
        urllib.request.urlopen(url, timeout=10).read()
    except Exception:
        pass
for name, tool_input in spec["calls"]:
    print(json.dumps({{"type": "assistant", "message": {{"content": [{{"type": "tool_use", "name": name,
                                                                     "input": tool_input}}]}}}}))
print(json.dumps({{"type": "result", "subtype": "success", "is_error": False, "num_turns": 4, "duration_ms": 1200,
                  "duration_api_ms": 1000, "total_cost_usd": 0.42, "structured_output": spec["output"],
                  "usage": {{"input_tokens": 10, "output_tokens": 20, "cache_read_input_tokens": 30,
                            "server_tool_use": {{"web_search_requests": 1, "web_fetch_requests": 2}}}},
                  "modelUsage": {{"claude-test": {{}}}}}}))
"""


class LauncherTest(unittest.TestCase):
    def setUp(self):
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), FakeSite)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        self.sample = self.dir / "sample.jsonl"
        self.sample.write_text(json.dumps({"gtin": GTIN, "brand": "ASUS", "model": "802.11BE",
                                           "offerNames": ["ASUS Vivobook 15 X1504VA"],
                                           "REPAIRABILITY_INDEX": "8.2"}) + "\n", encoding="utf-8")
        self.out = self.dir / "artefacts"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.tmp.cleanup()

    def fake_claude(self, tools, calls, output, fetch=()) -> tuple[Path, Path]:
        spec, record, script = self.dir / "spec.json", self.dir / "record.json", self.dir / "claude"
        calls = [call if isinstance(call, list) else [call, {}] for call in calls]
        spec.write_text(json.dumps({"tools": tools, "calls": calls, "output": output, "fetch": list(fetch)}),
                        encoding="utf-8")
        script.write_text(FAKE_CLAUDE.format(spec=str(spec), record=str(record)), encoding="utf-8")
        script.chmod(0o755)
        return script, record

    def output(self) -> dict:
        output = empty_output(LAPTOP)
        product = f"{self.base}/product"
        output["parameters"]["WEIGHT"] = {"values": [value(url=product, quote="Poids : 1,8 kg")], "notFound": False}
        output["parameters"]["WARRANTY"] = {"values": [value(url=product, value="3", unit="ans",
                                                             quote="Garantie 3 ans")], "notFound": False}
        output["parameters"]["REPAIRABILITY_INDEX"] = {
            "values": [value(url=f"{self.base}/blocked", value="8,2", unit="/10", quote="Indice 8,2/10")],
            "notFound": False}
        output["consultedUrls"] = [product]
        return output

    def run_collect(self, claude: Path, isolate: bool = False) -> tuple[int, str]:
        env = {"PATH": os.environ.get("PATH", ""), "EXTENDED_EPREL_CLAUDE_CODE_OAUTH_TOKEN": "test-token",
               "GH_TOKEN": "must-not-leak"}
        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(io.StringIO()):
            code = collect.main(["--sheet", str(TOOL_DIR / "categories" / "laptop.yml"), "--sample", str(self.sample),
                                 "--out", str(self.out), "--claude", str(claude), "--pause", "0",
                                 "--host-delay", "0", "--model", "claude-test",
                                 "--isolate" if isolate else "--no-isolate"], env_source=env, guard=LOCAL_SITES)
        return code, stdout.getvalue()

    def test_end_to_end_run_controls_quotes_and_records_costs(self):
        claude, record = self.fake_claude(["StructuredOutput", "WebFetch", "WebSearch"], ["WebSearch", "WebFetch"],
                                          self.output())
        code, _ = self.run_collect(claude)
        self.assertEqual(code, 0)
        call = json.loads(record.read_text(encoding="utf-8"))
        argv = call["argv"]
        self.assertEqual(argv[argv.index("--tools") + 1], "WebSearch,WebFetch")
        self.assertIn("--strict-mcp-config", argv)
        denied = argv[argv.index("--disallowedTools") + 1:argv.index("--strict-mcp-config")]
        for rule in ("mcp__*", "WebFetch(domain:localhost)", "WebFetch(domain:127.*.*.*)", "WebFetch(domain:10.*.*.*)",
                     "WebFetch(domain:169.254.*.*)", f"WebFetch(domain:{socket.gethostname().lower()})"):
            self.assertIn(rule, denied)
        self.assertNotIn("--mcp-config", argv)
        self.assertEqual(argv[argv.index("--permission-mode") + 1], "dontAsk")
        self.assertEqual(call["env"], ["CLAUDE_CODE_OAUTH_TOKEN", "DISABLE_AUTOUPDATER", "HOME", "PATH"])
        self.assertEqual(call["cwd"], [])
        self.assertNotIn("8.2", call["prompt"])

        controlled = json.loads((self.out / "laptop" / GTIN / "controlled.json").read_text(encoding="utf-8"))
        weight = controlled["parameters"]["WEIGHT"]["values"][0]
        self.assertEqual((weight["status"], weight["normalized"]), ("kept", {"value": "1.8", "unit": "kg"}))
        self.assertEqual(len(weight["snapshot"]["sha256"]), 64)
        self.assertEqual(controlled["parameters"]["WARRANTY"]["values"][0]["motif"], "quote_not_on_page")
        self.assertEqual(controlled["parameters"]["REPAIRABILITY_INDEX"]["values"][0]["motif"], "fetch_blocked")
        self.assertEqual(controlled["rejections"], {"quote_not_on_page": 1, "fetch_blocked": 1})
        self.assertTrue(list((self.out / "laptop" / GTIN / "snapshots").glob("*.txt")))
        self.assertTrue((self.out / "laptop" / GTIN / "egress.jsonl").exists())

        with (self.out / "runs.csv").open(encoding="utf-8") as handle:
            rows = list(csv.DictReader(handle))
        self.assertEqual([(r["status"], r["costUsd"], r["numTurns"], r["cliVersion"], r["valuesKept"]) for r in rows],
                         [("ok", "0.42", "4", "9.9.9", "1")])

        _, printed = self.run_collect(claude)  # resume: the GTIN is skipped
        self.assertIn("0 run(s), 0 product(s) left", printed)

        summary = self.dir / "summary"
        with contextlib.redirect_stdout(io.StringIO()):
            summarize.main(["--artefacts", str(self.out), "--csv-dir", str(summary)])
        with (summary / "products.csv").open(encoding="utf-8") as handle:
            product = next(csv.DictReader(handle))
        self.assertEqual((product["realCriteria"], product["kept"], product["rejected"]), ("1", "1", "2"))
        self.assertIn("fetch_blocked", (summary / "rejections.csv").read_text(encoding="utf-8"))

    def test_a_run_with_another_tool_is_void(self):
        claude, _ = self.fake_claude(["Bash", "StructuredOutput", "WebFetch", "WebSearch"], [], self.output())
        self.run_collect(claude)
        failed = json.loads((self.out / "laptop" / GTIN / "failed.json").read_text(encoding="utf-8"))
        self.assertEqual(failed["status"], "sandbox_violation")
        self.assertFalse((self.out / "laptop" / GTIN / "controlled.json").exists())

        claude, _ = self.fake_claude(["StructuredOutput", "WebFetch", "WebSearch"], ["Read"], self.output())
        self.run_collect(claude)
        failed = json.loads((self.out / "laptop" / GTIN / "failed.json").read_text(encoding="utf-8"))
        self.assertEqual((failed["status"], failed["detail"]), ("sandbox_violation", "tools called: Read"))

    def test_a_webfetch_to_a_non_public_destination_voids_the_run(self):
        def parsed(*urls):
            return collect.parse_transcript([json.dumps(event) for event in (
                {"type": "system", "subtype": "init", "tools": ["WebFetch", "WebSearch"], "mcp_servers": []},
                *({"type": "assistant", "message": {"content": [
                    {"type": "tool_use", "name": "WebFetch", "input": {"url": url, "prompt": "p"}}]}} for url in urls))])

        guard = quote_check.DestinationGuard(resolver=lambda host: {"shop.example": ["93.184.215.14"],
                                                                     "es.example": ["10.0.0.9"]}[host])
        self.assertIsNone(collect.sandbox_violation(parsed("https://shop.example/p"), guard))
        self.assertIn("non-public address 10.0.0.9",
                      collect.sandbox_violation(parsed("https://shop.example/p", "http://es.example/_search"), guard))
        self.assertIn("127.0.0.1", collect.sandbox_violation(parsed("http://127.0.0.1:9200/"), guard))
        self.assertIn("port 9200", collect.sandbox_violation(parsed("https://shop.example:9200/"), guard))
        self.assertIn("10.0.0.9", collect.sandbox_violation(parsed("es.example/_search"), guard))  # no scheme

        claude, _ = self.fake_claude(["StructuredOutput", "WebFetch", "WebSearch"],
                                     [["WebFetch", {"url": "http://169.254.169.254/latest/meta-data/"}]],
                                     self.output())
        self.run_collect(claude)
        failed = json.loads((self.out / "laptop" / GTIN / "failed.json").read_text(encoding="utf-8"))
        self.assertEqual(failed["status"], "sandbox_violation")
        self.assertFalse((self.out / "laptop" / GTIN / "controlled.json").exists())

    @unittest.skipUnless(has_isolation(), "rootlesskit cannot create a network namespace here")
    def test_an_isolated_run_goes_out_through_the_egress_proxy_only(self):
        claude, record = self.fake_claude(["StructuredOutput", "WebFetch", "WebSearch"], ["WebFetch"], self.output(),
                                          fetch=[f"{self.base}/product"])
        code, printed = self.run_collect(claude, isolate=True)
        self.assertEqual(code, 0, printed)
        call = json.loads(record.read_text(encoding="utf-8"))
        self.assertEqual(call["env"], ["CLAUDE_CODE_OAUTH_TOKEN", "DISABLE_AUTOUPDATER", "HOME", "HTTPS_PROXY",
                                       "HTTP_PROXY", "PATH", "http_proxy", "https_proxy"])
        directory = self.out / "laptop" / GTIN
        self.assertTrue(json.loads((directory / "controlled.json").read_text(encoding="utf-8"))["isolated"])
        events = [json.loads(line) for line in (directory / "egress.jsonl").read_text(encoding="utf-8").splitlines()]
        self.assertIn(("agent", "GET", "allowed"), [(e["from"], e["method"], e["decision"]) for e in events])

        (directory / "controlled.json").unlink()
        claude, _ = self.fake_claude(["StructuredOutput", "WebFetch", "WebSearch"], [], self.output(),
                                     fetch=["http://169.254.169.254/latest/meta-data/"])
        self.run_collect(claude, isolate=True)
        failed = json.loads((directory / "failed.json").read_text(encoding="utf-8"))
        self.assertEqual(failed["status"], "sandbox_violation")
        self.assertIn("egress refused (1): 169.254.169.254:80", failed["detail"])

    def test_artefacts_must_stay_outside_the_repository(self):
        with self.assertRaises(SystemExit):
            collect.check_out_dir(TOOL_DIR / "artefacts")


if __name__ == "__main__":
    unittest.main()
