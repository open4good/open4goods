"""Tests for scripts/check_beta_product_pages.py (GOU-3083): fixtures with and without lowPrice."""

from __future__ import annotations

import contextlib
import importlib.util
import io
import json
import os
import sys
import tempfile
import unittest
import unittest.mock
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "check_beta_product_pages.py"
FIXTURES = Path(__file__).resolve().parent / "fixtures" / "beta-product-pages"
spec = importlib.util.spec_from_file_location("check_beta_product_pages", SCRIPT)
checker = importlib.util.module_from_spec(spec)
assert spec.loader is not None
sys.modules[spec.name] = checker
spec.loader.exec_module(checker)

OK_HTML = (FIXTURES / "product-ok.html").read_text(encoding="utf-8")
NO_LOW_PRICE_HTML = (FIXTURES / "product-without-lowprice.html").read_text(encoding="utf-8")
PAGE = checker.Page("tv", "/televiseurs/8806096714850-lg-55nu850b6la")


def page_html(*blocks: str) -> str:
    scripts = "".join(f'<script type="application/ld+json">{block}</script>' for block in blocks)
    return f"<html><head>{scripts}</head><body></body></html>"


def product(offers: object) -> str:
    return json.dumps({"@context": "https://schema.org", "@type": "Product", "name": "X", "offers": offers})


def problems(html: str, status: int = 200) -> tuple[str, ...]:
    return checker.evaluate(PAGE, checker.Response(status, None, html)).problems


class EvaluateTest(unittest.TestCase):
    def test_conforming_fixture_passes(self) -> None:
        self.assertEqual(problems(OK_HTML), ())

    def test_fixture_without_low_price_fails(self) -> None:
        self.assertEqual(problems(NO_LOW_PRICE_HTML), ("AggregateOffer without lowPrice",))

    def test_non_200_fails_with_its_redirect_target(self) -> None:
        response = checker.Response(301, "/televiseurs/new-slug", "")
        self.assertEqual(checker.evaluate(PAGE, response).problems, ("HTTP 301 -> /televiseurs/new-slug",))

    def test_request_error_fails(self) -> None:
        response = checker.Response(None, None, "", "timed out")
        self.assertEqual(checker.evaluate(PAGE, response).problems, ("request failed: timed out",))

    def test_page_without_json_ld_fails(self) -> None:
        self.assertEqual(problems("<html><body>Produit</body></html>"), ("no application/ld+json block",))

    def test_invalid_json_ld_block_fails_even_when_the_product_is_complete(self) -> None:
        html = page_html("{not json", product({"@type": "AggregateOffer", "lowPrice": 10, "priceCurrency": "EUR"}))
        self.assertEqual(len(problems(html)), 1)
        self.assertTrue(problems(html)[0].startswith("JSON-LD block 1 invalid"))

    def test_missing_product_fails(self) -> None:
        self.assertEqual(problems(page_html('{"@type":"WebSite"}')), ("no Product in JSON-LD",))

    def test_single_offer_is_not_an_aggregate_offer(self) -> None:
        html = page_html(product({"@type": "Offer", "price": 10, "priceCurrency": "EUR"}))
        self.assertEqual(problems(html), ("Product without AggregateOffer",))

    def test_low_price_must_be_a_json_number(self) -> None:
        for value in ("449.99", None, True):
            with self.subTest(value=value):
                html = page_html(product({"@type": "AggregateOffer", "lowPrice": value, "priceCurrency": "EUR"}))
                self.assertTrue(problems(html)[0].startswith("AggregateOffer lowPrice is not a number"))

    def test_price_currency_is_required(self) -> None:
        html = page_html(product({"@type": "AggregateOffer", "lowPrice": 10}))
        self.assertEqual(problems(html), ("AggregateOffer without priceCurrency",))

    def test_product_type_list_and_offers_list_are_read(self) -> None:
        block = json.dumps(
            [{"@type": ["Product", "IndividualProduct"], "offers": [{"@type": "AggregateOffer", "lowPrice": 0, "priceCurrency": "EUR"}]}]
        )
        self.assertEqual(problems(page_html(block)), ())


class MainTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.pages = Path(self.tmp.name) / "pages.json"
        self.pages.write_text(
            json.dumps(
                {
                    "pages": [
                        {"vertical": "tv", "path": "/televiseurs/ok"},
                        {"vertical": "oven", "path": "/fours/sans-low-price"},
                        {"vertical": "dishwasher", "path": "/lave-vaisselles/ok"},
                    ]
                }
            ),
            encoding="utf-8",
        )
        self.summary = Path(self.tmp.name) / "summary.md"

    def run_main(self, site: dict[str, checker.Response], *extra: str, env: dict[str, str] | None = None):
        requested: list[str] = []

        def fetch(url: str) -> checker.Response:
            requested.append(url)
            return site.get(url, checker.Response(404, None, ""))

        stdout = io.StringIO()
        environment = {"GITHUB_STEP_SUMMARY": str(self.summary), **({"BETA_BASIC_AUTH": "qa:secret"} if env is None else env)}
        with unittest.mock.patch.dict(os.environ, environment, clear=True), contextlib.redirect_stdout(stdout):
            code = checker.main(
                ["--base-url", "https://beta.example/", "--pages", str(self.pages), *extra],
                fetch=fetch,
                sleep=lambda _seconds: None,
            )
        return code, stdout.getvalue(), requested

    def test_every_page_is_checked_before_failing_and_the_failure_is_reported(self) -> None:
        site = {
            "https://beta.example/televiseurs/ok": checker.Response(200, None, OK_HTML),
            "https://beta.example/fours/sans-low-price": checker.Response(200, None, NO_LOW_PRICE_HTML),
            "https://beta.example/lave-vaisselles/ok": checker.Response(200, None, OK_HTML),
        }
        code, output, requested = self.run_main(site)
        self.assertEqual(code, 1)
        self.assertEqual(len(requested), 3)
        self.assertIn("3 page(s) checked on https://beta.example: 2 OK, 1 failing.", output)
        self.assertIn("| oven | `/fours/sans-low-price` | 200 | AggregateOffer without lowPrice |", output)
        self.assertNotIn("/televiseurs/ok`", output)
        self.assertEqual(self.summary.read_text(encoding="utf-8"), output)

    def test_all_conforming_pages_pass(self) -> None:
        site = {
            f"https://beta.example{path}": checker.Response(200, None, OK_HTML)
            for path in ("/televiseurs/ok", "/fours/sans-low-price", "/lave-vaisselles/ok")
        }
        code, output, _ = self.run_main(site)
        self.assertEqual(code, 0)
        self.assertIn("3 OK, 0 failing", output)

    def test_wait_polls_the_first_page_until_ready(self) -> None:
        answers = [checker.Response(502, None, ""), checker.Response(None, None, "", "refused")]

        def fetch(_url: str) -> checker.Response:
            return answers.pop(0) if answers else checker.Response(200, None, OK_HTML)

        response = checker.wait_until_ready("https://beta.example/televiseurs/ok", fetch, 600, 15, lambda _s: None)
        self.assertEqual(response.status, 200)
        self.assertEqual(answers, [])

    def test_wait_is_bounded(self) -> None:
        now = [0.0]

        def sleep(seconds: float) -> None:
            now[0] += seconds

        response = checker.wait_until_ready(
            "https://beta.example/x", lambda _url: checker.Response(503, None, ""), 60, 15, sleep, lambda: now[0]
        )
        self.assertEqual(response.status, 503)
        self.assertLessEqual(now[0], 60)

    def test_unauthorized_beta_stops_at_once_and_names_the_secret(self) -> None:
        code, output, requested = self.run_main(
            {"https://beta.example/televiseurs/ok": checker.Response(401, None, "")}, "--wait-timeout", "600"
        )
        self.assertEqual(code, 1)
        self.assertEqual(len(requested), 1)
        self.assertIn("set BETA_BASIC_AUTH", output)

    def test_refused_source_stops_the_run_and_keeps_the_partial_report(self) -> None:
        def fetch(url: str) -> checker.Response:
            if url.endswith("/fours/sans-low-price"):
                raise checker.SourceRefused(f"{url} answered 429")
            return checker.Response(200, None, OK_HTML)

        stdout = io.StringIO()
        with unittest.mock.patch.dict(os.environ, {}, clear=True), contextlib.redirect_stdout(stdout):
            code = checker.main(["--base-url", "https://beta.example", "--pages", str(self.pages)], fetch=fetch)
        self.assertEqual(code, 1)
        self.assertIn("1 page(s) checked", stdout.getvalue())
        self.assertIn("answered 429; the run stops instead of retrying (2 page(s) not checked)", stdout.getvalue())

    def test_skip_without_auth_warns_and_passes(self) -> None:
        code, output, requested = self.run_main({}, "--skip-without-auth", env={})
        self.assertEqual(code, 0)
        self.assertEqual(requested, [])
        self.assertIn("::warning title=Beta product pages check skipped::BETA_BASIC_AUTH is not set", output)

    def test_basic_auth_header_comes_from_the_environment(self) -> None:
        with unittest.mock.patch.dict(os.environ, {"BETA_BASIC_AUTH": "qa:secret"}, clear=True):
            self.assertEqual(checker.request_headers()["Authorization"], "Basic cWE6c2VjcmV0")
        with unittest.mock.patch.dict(os.environ, {}, clear=True):
            self.assertNotIn("Authorization", checker.request_headers())


class PageListTest(unittest.TestCase):
    def test_versioned_list_covers_every_enabled_vertical(self) -> None:
        pages = checker.load_pages(checker.DEFAULT_PAGES)
        verticals_dir = Path(__file__).resolve().parents[2] / "verticals" / "src" / "main" / "resources" / "verticals"
        enabled = {
            path.stem
            for path in verticals_dir.glob("*.yml")
            if not path.name.startswith("_") and "\nenabled: true" in "\n" + path.read_text(encoding="utf-8")
        }
        self.assertGreaterEqual(len(pages), 35)
        self.assertEqual(len({page.path for page in pages}), len(pages))
        self.assertEqual({page.vertical for page in pages}, enabled)
        for page in pages:
            self.assertRegex(page.path, r"^/[a-z-]+/\d{8,14}-[a-z0-9-]+$")


if __name__ == "__main__":
    unittest.main()
