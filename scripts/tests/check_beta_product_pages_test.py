"""Tests for scripts/check_beta_product_pages.py (GOU-3083): fixtures with and without lowPrice, redirects (GOU-3604),
products without offer as warnings unless they are the majority of their vertical (GOU-4294), 5xx retried within a
shared budget (GOU-4973)."""

from __future__ import annotations

import contextlib
import http.client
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

    def test_missing_product_is_a_warning(self) -> None:
        result = checker.evaluate(PAGE, checker.Response(200, None, page_html('{"@type":"WebSite"}')))
        self.assertEqual(result.problems, ())
        self.assertEqual(result.warnings, ("no Product in JSON-LD",))

    def test_single_offer_is_not_an_aggregate_offer_and_is_a_warning(self) -> None:
        html = page_html(product({"@type": "Offer", "price": 10, "priceCurrency": "EUR"}))
        result = checker.evaluate(PAGE, checker.Response(200, None, html))
        self.assertEqual(result.problems, ())
        self.assertEqual(result.warnings, ("Product without AggregateOffer",))

    def test_missing_product_with_an_invalid_block_fails(self) -> None:
        result = checker.evaluate(PAGE, checker.Response(200, None, page_html("{not json", '{"@type":"WebSite"}')))
        self.assertEqual(result.warnings, ())
        self.assertEqual(result.problems[1:], ("no Product in JSON-LD",))
        self.assertTrue(result.problems[0].startswith("JSON-LD block 1 invalid"))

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


class RedirectTest(unittest.TestCase):
    """GOU-3604: a drifted slug is followed only to the same EAN under the same vertical prefix."""

    BASE = "https://beta.example"
    PAGE = checker.Page("air-conditioner", "/climatiseurs/8710103961987-old-slug")

    def check(self, site: dict[str, checker.Response]) -> tuple[checker.CheckResult, list[str]]:
        requested: list[str] = []

        def fetch(url: str) -> checker.Response:
            requested.append(url)
            return site.get(url, checker.Response(404, None, ""))

        return checker.fetch_following(self.PAGE, self.BASE, fetch), requested

    def moved(self, location: str, status: int = 301) -> checker.Response:
        return checker.Response(status, location, "")

    def test_same_ean_and_vertical_is_followed_and_checked(self) -> None:
        for status in (301, 308):
            with self.subTest(status=status):
                result, requested = self.check(
                    {
                        f"{self.BASE}{self.PAGE.path}": self.moved("/climatiseurs/8710103961987-new-slug", status),
                        f"{self.BASE}/climatiseurs/8710103961987-new-slug": checker.Response(200, None, OK_HTML),
                    }
                )
                self.assertTrue(result.ok, result.problems)
                self.assertEqual(result.redirected_to, "/climatiseurs/8710103961987-new-slug")
                self.assertEqual(len(requested), 2)

    def test_absolute_location_on_the_same_site_is_followed(self) -> None:
        result, _ = self.check(
            {
                f"{self.BASE}{self.PAGE.path}": self.moved(f"{self.BASE}/climatiseurs/8710103961987-new"),
                f"{self.BASE}/climatiseurs/8710103961987-new": checker.Response(200, None, OK_HTML),
            }
        )
        self.assertTrue(result.ok, result.problems)

    def test_followed_target_is_still_checked(self) -> None:
        result, _ = self.check(
            {
                f"{self.BASE}{self.PAGE.path}": self.moved("/climatiseurs/8710103961987-new"),
                f"{self.BASE}/climatiseurs/8710103961987-new": checker.Response(200, None, NO_LOW_PRICE_HTML),
            }
        )
        self.assertEqual(result.problems, ("AggregateOffer without lowPrice",))
        self.assertEqual(result.redirected_to, "/climatiseurs/8710103961987-new")

    def test_other_ean_fails_with_its_target(self) -> None:
        result, requested = self.check({f"{self.BASE}{self.PAGE.path}": self.moved("/climatiseurs/8710103961988-other")})
        self.assertEqual(
            result.problems, ("HTTP 301 -> /climatiseurs/8710103961988-other: redirect to another EAN than 8710103961987",)
        )
        self.assertEqual(len(requested), 1)

    def test_other_vertical_fails(self) -> None:
        result, _ = self.check({f"{self.BASE}{self.PAGE.path}": self.moved("/frigos/8710103961987-old-slug")})
        self.assertEqual(
            result.problems, ("HTTP 301 -> /frigos/8710103961987-old-slug: redirect to another vertical than /climatiseurs/",)
        )

    def test_target_without_vertical_prefix_fails(self) -> None:
        location = "/8710103961987-climatiseur-philips-bhd35110-2021"
        result, requested = self.check({f"{self.BASE}{self.PAGE.path}": self.moved(location)})
        self.assertFalse(result.ok)
        self.assertEqual(result.status, 301)
        self.assertEqual(result.problems, (f"HTTP 301 -> {location}: redirect without the vertical prefix /climatiseurs/",))
        self.assertEqual(len(requested), 1)

    def test_other_site_and_temporary_redirects_fail(self) -> None:
        result, _ = self.check({f"{self.BASE}{self.PAGE.path}": self.moved("https://evil.example/climatiseurs/8710103961987-x")})
        self.assertIn("redirect to another site", result.problems[0])
        result, _ = self.check({f"{self.BASE}{self.PAGE.path}": self.moved("/climatiseurs/8710103961987-x", 302)})
        self.assertEqual(result.problems, ("HTTP 302 -> /climatiseurs/8710103961987-x",))

    def test_loop_fails(self) -> None:
        result, requested = self.check(
            {
                f"{self.BASE}{self.PAGE.path}": self.moved("/climatiseurs/8710103961987-a"),
                f"{self.BASE}/climatiseurs/8710103961987-a": self.moved(self.PAGE.path),
            }
        )
        self.assertEqual(result.problems, (f"HTTP 301 -> {self.PAGE.path}: redirect loop",))
        self.assertEqual(len(requested), 2)

    def test_more_than_three_hops_fails(self) -> None:
        paths = [self.PAGE.path] + [f"/climatiseurs/8710103961987-hop{index}" for index in range(1, 6)]
        site = {f"{self.BASE}{source}": self.moved(target) for source, target in zip(paths, paths[1:])}
        result, requested = self.check(site)
        self.assertEqual(result.problems, ("HTTP 301 -> /climatiseurs/8710103961987-hop4: more than 3 redirects",))
        self.assertEqual(len(requested), 4)

    def test_three_hops_are_allowed(self) -> None:
        paths = [self.PAGE.path] + [f"/climatiseurs/8710103961987-hop{index}" for index in range(1, 4)]
        site = {f"{self.BASE}{source}": self.moved(target) for source, target in zip(paths, paths[1:])}
        site[f"{self.BASE}{paths[-1]}"] = checker.Response(200, None, OK_HTML)
        result, _ = self.check(site)
        self.assertTrue(result.ok, result.problems)
        self.assertEqual(result.redirected_to, paths[-1])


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
        environment = {"GITHUB_STEP_SUMMARY": str(self.summary), **({"BETA_ACCESS_TOKEN": "tok-123"} if env is None else env)}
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

    def test_redirected_page_passes_with_a_note_and_a_bad_redirect_fails_with_its_target(self) -> None:
        site = {
            "https://beta.example/televiseurs/ok": checker.Response(301, "/televiseurs/ok-v2", ""),
            "https://beta.example/televiseurs/ok-v2": checker.Response(200, None, OK_HTML),
            "https://beta.example/fours/sans-low-price": checker.Response(301, "/sans-low-price", ""),
            "https://beta.example/lave-vaisselles/ok": checker.Response(200, None, OK_HTML),
        }
        code, output, _ = self.run_main(site, "--wait-timeout", "600")
        self.assertEqual(code, 1)
        self.assertIn("3 page(s) checked on https://beta.example: 2 OK, 1 failing.", output)
        self.assertIn(
            "| oven | `/fours/sans-low-price` | 301 | HTTP 301 -> /sans-low-price: redirect without the vertical prefix /fours/ |",
            output,
        )
        self.assertIn("| tv | `/televiseurs/ok` | redirected to `/televiseurs/ok-v2` |", output)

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
        self.assertIn("set BETA_ACCESS_TOKEN (beta access)", output)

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

    def test_require_auth_without_any_secret_fails_explicitly(self) -> None:
        code, output, requested = self.run_main({}, "--require-auth", env={})
        self.assertEqual(code, 1)
        self.assertEqual(requested, [])
        self.assertIn(
            "::error title=Beta product pages check failed::BETA_ACCESS_TOKEN is not set",
            output,
        )

    def test_require_auth_passes_with_the_access_token_alone(self) -> None:
        site = {
            f"https://beta.example{path}": checker.Response(200, None, OK_HTML)
            for path in ("/televiseurs/ok", "/fours/sans-low-price", "/lave-vaisselles/ok")
        }
        code, _, requested = self.run_main(site, "--require-auth", env={"BETA_ACCESS_TOKEN": "tok-123"})
        self.assertEqual(code, 0)
        self.assertEqual(len(requested), 3)

    def test_access_token_header_comes_from_the_environment(self) -> None:
        with unittest.mock.patch.dict(os.environ, {"BETA_ACCESS_TOKEN": "tok-123"}, clear=True):
            headers = checker.request_headers()
        self.assertEqual(headers["X-Nudger-Beta-Access"], "tok-123")
        self.assertNotIn("Authorization", headers)

    def test_basic_auth_is_no_longer_sent(self) -> None:
        env = {"BETA_ACCESS_TOKEN": "tok-123", "BETA_BASIC_AUTH": "qa:secret"}
        with unittest.mock.patch.dict(os.environ, env, clear=True):
            headers = checker.request_headers()
        self.assertEqual(headers["X-Nudger-Beta-Access"], "tok-123")
        self.assertNotIn("Authorization", headers)
        with unittest.mock.patch.dict(os.environ, {"BETA_BASIC_AUTH": "qa:secret"}, clear=True):
            headers = checker.request_headers()
        self.assertNotIn("Authorization", headers)
        self.assertNotIn("X-Nudger-Beta-Access", headers)

    def test_secret_values_never_reach_the_output(self) -> None:
        env = {"BETA_ACCESS_TOKEN": "tok-123", "BETA_BASIC_AUTH": "qa:secret"}
        pages = {
            "https://beta.example/televiseurs/ok": checker.Response(401, None, ""),
        }
        _, output, _ = self.run_main(pages, "--wait-timeout", "600", env=env)
        self.assertNotIn("tok-123", output)
        self.assertNotIn("secret", output)
        self.assertNotIn("cWE6c2VjcmV0", output)


class RetryTest(unittest.TestCase):
    """A 5xx during the check is retried within a budget shared by the run (GOU-4973)."""

    OK = checker.Response(200, None, OK_HTML)

    def setUp(self) -> None:
        self.now = 0.0
        self.requested: list[str] = []

    def sleep(self, seconds: float) -> None:
        self.now += seconds

    def retrying(self, answers: dict[str, list[checker.Response]], budget: float = 60, cost: float = 0):
        """Answers of each URL in order, the last one for ever; ``cost`` is the duration of a request."""

        def fetch(url: str) -> checker.Response:
            self.requested.append(url)
            self.now += cost
            return answers[url].pop(0) if len(answers[url]) > 1 else answers[url][0]

        return checker.RetryingFetch(fetch, budget, 10, self.sleep, lambda: self.now)

    def test_passing_5xx_and_refused_connection_are_retried_and_recorded(self) -> None:
        fetch = self.retrying(
            {"/a": [checker.Response(503, None, ""), checker.Response(None, None, "", "refused"), self.OK], "/b": [self.OK]}
        )
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual((fetch("/a").status, fetch("/b").status), (200, 200))
        self.assertEqual(self.requested, ["/a", "/a", "/a", "/b"])
        self.assertEqual(fetch.recovered, {"/a": "HTTP 503"})

    def test_lasting_5xx_fails_and_the_budget_is_shared_by_the_pages(self) -> None:
        down = checker.Response(500, None, "")
        fetch = self.retrying({"/a": [down], "/b": [down]})
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual((fetch("/a").status, fetch("/b").status), (500, 500))
        self.assertEqual(self.requested, ["/a"] * 7 + ["/b"])
        self.assertEqual(self.now, 60)
        self.assertEqual(fetch.recovered, {})

    def test_slow_answers_count_in_the_budget(self) -> None:
        fetch = self.retrying({"/a": [checker.Response(None, None, "", "timed out")]}, cost=30)
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertIsNone(fetch("/a").status)
        self.assertEqual(len(self.requested), 3)

    def test_other_statuses_are_not_retried(self) -> None:
        for status in (301, 302, 401, 404):
            with self.subTest(status=status):
                self.requested.clear()
                fetch = self.retrying({"/a": [checker.Response(status, "/b", ""), self.OK]})
                self.assertEqual(fetch("/a").status, status)
                self.assertEqual(self.requested, ["/a"])
                self.assertEqual(fetch.recovered, {})

    def test_refused_source_is_not_retried(self) -> None:
        def fetch(_url: str) -> checker.Response:
            self.requested.append(_url)
            raise checker.SourceRefused("answered 429")

        with self.assertRaises(checker.SourceRefused):
            checker.RetryingFetch(fetch, 60, 10, self.sleep, lambda: self.now)("/a")
        self.assertEqual(self.requested, ["/a"])

    def test_an_answer_cut_by_a_restart_is_an_error_to_retry(self) -> None:
        response = unittest.mock.MagicMock()
        response.__enter__.return_value.read.side_effect = http.client.IncompleteRead(b"<html>")
        with unittest.mock.patch("urllib.request.OpenerDirector.open", return_value=response):
            answer = checker.http_fetch(1)("https://beta.example/a")
        self.assertIsNone(answer.status)
        self.assertIn("IncompleteRead", answer.error)

    def test_the_run_reports_the_recovered_page_and_passes(self) -> None:
        answers = [checker.Response(503, None, ""), self.OK]
        with tempfile.TemporaryDirectory() as folder:
            pages = Path(folder) / "pages.json"
            pages.write_text(json.dumps({"pages": [{"vertical": "oven", "path": "/fours/a"}]}), encoding="utf-8")
            stdout = io.StringIO()
            with unittest.mock.patch.dict(os.environ, {}, clear=True), contextlib.redirect_stdout(stdout):
                code = checker.main(
                    ["--base-url", "https://beta.example", "--pages", str(pages), "--retry-timeout", "300"],
                    fetch=lambda _url: answers.pop(0),
                    sleep=lambda _seconds: None,
                )
        self.assertEqual(code, 0)
        self.assertIn("1 OK, 0 failing", stdout.getvalue())
        self.assertIn("1 request(s) answered only after a retry", stdout.getvalue())
        self.assertIn("| `/fours/a` | HTTP 503 |", stdout.getvalue())


class WithoutOfferTest(unittest.TestCase):
    """A product without offer is a warning in a healthy vertical, a failure when it is more than half of it."""

    NO_PRODUCT_HTML = page_html('{"@type":"WebSite"}')

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.pages = Path(self.tmp.name) / "pages.json"
        self.summary = Path(self.tmp.name) / "summary.md"

    def run_main(self, pages: dict[str, str]) -> tuple[int, str]:
        """``pages`` maps each listed path to its HTML; the vertical is the first path segment."""
        listed = [{"vertical": path.split("/")[1], "path": path} for path in pages]
        self.pages.write_text(json.dumps({"pages": listed}), encoding="utf-8")
        stdout = io.StringIO()
        with unittest.mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(self.summary)}, clear=True):
            with contextlib.redirect_stdout(stdout):
                code = checker.main(
                    ["--base-url", "https://beta.example", "--pages", str(self.pages)],
                    fetch=lambda url: checker.Response(200, None, pages[url.removeprefix("https://beta.example")]),
                    sleep=lambda _seconds: None,
                )
        return code, stdout.getvalue()

    def test_one_page_without_product_in_a_healthy_vertical_is_a_warning(self) -> None:
        code, output = self.run_main(
            {"/fours/a": OK_HTML, "/fours/b": self.NO_PRODUCT_HTML, "/fours/c": OK_HTML, "/frigos/a": OK_HTML}
        )
        self.assertEqual(code, 0)
        self.assertIn("4 page(s) checked on https://beta.example: 4 OK, 0 failing. 1 OK page(s) with a warning.", output)
        self.assertIn(
            "| fours | `/fours/b` | no Product in JSON-LD: product without offer, "
            "replace it in `scripts/beta-product-pages.json` |",
            output,
        )
        self.assertEqual(self.summary.read_text(encoding="utf-8"), output)

    def test_half_of_a_vertical_without_offer_is_still_a_warning(self) -> None:
        code, output = self.run_main({"/fours/a": OK_HTML, "/fours/b": self.NO_PRODUCT_HTML})
        self.assertEqual(code, 0)
        self.assertIn("2 OK, 0 failing. 1 OK page(s) with a warning.", output)

    def test_majority_of_a_vertical_without_product_fails(self) -> None:
        single_offer = page_html(product({"@type": "Offer", "price": 10, "priceCurrency": "EUR"}))
        code, output = self.run_main(
            {"/fours/a": self.NO_PRODUCT_HTML, "/fours/b": single_offer, "/fours/c": OK_HTML, "/frigos/a": OK_HTML}
        )
        self.assertEqual(code, 1)
        self.assertIn("4 page(s) checked on https://beta.example: 2 OK, 2 failing.", output)
        self.assertIn(
            "| fours | `/fours/a` | 200 | no Product in JSON-LD; 2/3 pages of fours without offer: rendering regression? |",
            output,
        )
        self.assertIn("| fours | `/fours/b` | 200 | Product without AggregateOffer; 2/3 pages of fours", output)
        self.assertNotIn("with a warning", output)

    def test_every_page_of_a_vertical_without_offer_fails(self) -> None:
        code, _ = self.run_main({"/fours/a": self.NO_PRODUCT_HTML, "/fours/b": self.NO_PRODUCT_HTML, "/frigos/a": OK_HTML})
        self.assertEqual(code, 1)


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
