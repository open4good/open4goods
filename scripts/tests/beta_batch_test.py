#!/usr/bin/env python3
"""Tests of scripts/deploy/beta_batch.py (GOU-5868): main() against a fake `ssh` that runs the remote command here, the
real `curl` and a fake api on the loopback. The clock is fake: a sleep only moves it. Nothing leaves the machine."""

from __future__ import annotations

import contextlib
import gzip
import importlib.util
import io
import json
import os
import signal
import sys
import tempfile
import threading
import unittest
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "deploy" / "beta_batch.py"
spec = importlib.util.spec_from_file_location("beta_batch", SCRIPT)
beta_batch = importlib.util.module_from_spec(spec)
sys.modules["beta_batch"] = beta_batch
spec.loader.exec_module(beta_batch)

COMMIT = "a" * 40
ADMIN_KEY = "sentinel-admin-key"
SSH_KEY = "sentinel-ssh-key"

FAKES = {
    # Records its arguments, cuts the calls asked by the test, else runs the last argument with the host paths mapped.
    "ssh": r"""#!/bin/sh
printf 'ssh %s\n' "$*" >> "$FAKE/argv"
for arg; do last=$arg; done
cut=none
case "$last" in *"-X POST"*) [ -f "$FAKE/cut" ] && cut=$(cat "$FAKE/cut") && rm "$FAKE/cut" ;; esac
[ "$cut" = before ] && { echo "ssh: connect to host 203.0.113.7 port 22: refused" >&2; exit 255; }
script=$(printf '%s' "$last" | sed -e "s#/etc/open4goods/#$FAKE/etc/#" -e "s#/opt/open4goods/#$FAKE/opt/#" \
  -e "s#127.0.0.1:8081#127.0.0.1:$FAKE_PORT#")
[ "$cut" = after ] && { sh -c "$script" > /dev/null; exit 255; }
exec sh -c "$script"
""",
    "curl": """#!/bin/sh
printf 'curl %s\\n' "$*" >> "$FAKE/argv"
exec "$REAL_CURL" "$@"
""",
    "uname": """#!/bin/sh
cat "$FAKE/hostname"
""",
    "date": """#!/bin/sh
echo "$FAKE_NOW"
""",
    "gh": """#!/bin/sh
printf 'gh %s\\n' "$*" >> "$FAKE/argv"
[ -f "$FAKE/compare" ] || { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }
cat "$FAKE/compare"
""",
}


def iso(moment: datetime) -> str:
    return moment.astimezone(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


class FakeClock:
    """Starts at a Paris date; each sleep moves it, then lets the fake api change its state."""

    def __init__(self, paris: str) -> None:
        self.moment = datetime.fromisoformat(paris).replace(tzinfo=beta_batch.PARIS).astimezone(timezone.utc)
        self.on_sleep = lambda: None
        self.publish()

    def publish(self) -> None:
        os.environ["FAKE_NOW"] = self.moment.strftime("%Y-%m-%dT%H:%M:%SZ")

    def now(self) -> datetime:
        return self.moment

    def sleep(self, duration: timedelta) -> None:
        self.moment += duration
        self.publish()
        self.on_sleep()


class FakeApi:
    """The routes of the contract of GOU-5867, and those of the projection and of the feeds."""

    def __init__(self) -> None:
        self.clock: FakeClock | None = None
        self.commit, self.running = COMMIT, None
        self.last_run: dict = {"state": "IDLE"}
        self.outcomes: dict[str, dict] = {}
        self.minutes: dict[str, int] = {}
        self.restart_during: str | None = None
        self.down_until: datetime | None = None
        self.status_route, self.old_status = True, 405
        self.source = {"id": "tco-certified", "enabled": True, "state": "IDLE", "lastReports": []}
        self.other = {"id": "brand-bosch", "enabled": True, "state": "IDLE", "lastReports": []}
        self.reports: dict[bool, dict | None] = {False: {"modifiedProducts": 12}, True: {"modifiedProducts": 0}}
        self.stuck = False
        self.queue: list[dict] = []
        self.feeds: list[dict] = []
        self.posts: list[str] = []
        self.launches = 0
        self.keys: set[str] = set()

    def handle(self, method: str, path: str, key: str) -> tuple[int, object]:
        self.keys.add(key)
        if self.down_until and self.clock.now() < self.down_until:
            return 503, None
        if method == "POST":
            self.posts.append(path)
            return self.launch(path)
        if path == "/batch/status" and not self.status_route:
            return self.old_status, None
        if path == "/batch/status":
            self.settle()
            body = {"commit": self.commit, "startedAt": "2026-12-31T08:00:00Z", "lastRun": self.last_run}
            return 200, body | ({"running": self.running} if self.running else {})
        if path == "/reference-datasets":
            self.settle_projection()
            return 200, [self.other, self.source]
        if path == "/feed/queue":
            return 200, self.queue
        if path == "/feeds/reads":
            return 200, {"feeds": self.feeds}
        return 404, None

    def launch(self, path: str) -> tuple[int, object]:
        if path.startswith("/reference-datasets/"):
            self.dry_run = path.endswith("dryRun=true")
            self.projected_at = self.clock.now()
            self.source["state"] = "QUEUED"
            return 202, None
        vertical = path.removeprefix("/batch/").split("?")[0]
        if vertical == "unknown":
            return 404, {"detail": "no vertical"}
        if self.running:
            return 409, {"detail": self.running}
        self.running = f"batch of vertical {vertical}"
        self.started_at = self.clock.now()
        self.launches += 1
        self.last_run = {"runId": f"run-{self.launches}", "vertical": vertical, "state": "RUNNING",
                         "eprelReplay": path.endswith("true"), "startedAt": iso(self.started_at)}
        return 202, self.last_run

    def settle(self) -> None:
        if self.last_run["state"] != "RUNNING":
            return
        vertical = self.last_run["vertical"]
        if self.restart_during == vertical:
            self.running, self.last_run = None, {"state": "IDLE"}
            return
        took = self.minutes.get(vertical, 1)
        if self.clock.now() - self.started_at < timedelta(minutes=took):
            return
        self.running = None
        end = f"Batch of vertical {vertical} : end in {took * 60} s (10 products, 2 completed) ; load 1 s, rejected=0"
        self.last_run |= {"state": "COMPLETED", "endLine": end, "rejected": 0} | self.outcomes.get(vertical, {})

    def settle_projection(self) -> None:
        if self.source["state"] == "IDLE" or self.stuck or self.clock.now() == self.projected_at:
            return
        self.source["state"] = "IDLE"
        report = self.reports[self.dry_run]
        if report is not None:
            start = {"dryRun": self.dry_run, "startedAt": iso(self.projected_at), "finishedAt": iso(self.clock.now())}
            self.source["lastReports"].insert(0, start | report)


class BetaBatchTest(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.fake = Path(folder.name)
        self.logs = self.fake / "opt" / "logs"
        self.logs.mkdir(parents=True)
        (self.logs / "batch-timings.log").touch()
        secret = self.fake / "etc" / "secrets" / "api" / "admin-key"
        secret.parent.mkdir(parents=True)
        secret.write_text(ADMIN_KEY)
        (self.fake / "hostname").write_text("nudger-beta\n")
        (self.fake / "argv").touch()
        (self.fake / "bin").mkdir()
        for name, text in FAKES.items():
            command = self.fake / "bin" / name
            command.write_text(text)
            command.chmod(0o755)

        self.api = api = FakeApi()

        class Handler(BaseHTTPRequestHandler):
            def answer(self) -> None:
                status, body = api.handle(self.command, self.path, self.headers.get("Authorization", ""))
                self.send_response(status)
                self.end_headers()
                self.wfile.write(b"" if body is None else json.dumps(body).encode())

            do_GET = do_POST = answer

            def log_message(self, *_) -> None:
                pass

        server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)

        env = {
            "PATH": f"{self.fake / 'bin'}:{os.environ['PATH']}", "FAKE": str(self.fake),
            "FAKE_PORT": str(server.server_port), "REAL_CURL": beta_batch.subprocess.run(
                ["which", "curl"], capture_output=True, text=True, check=True).stdout.strip(),
            "GITHUB_STEP_SUMMARY": str(self.fake / "summary"), "GITHUB_REPOSITORY": "open4good/open4goods",
            "DEPLOY_SSH_HOST": "beta.invalid", "DEPLOY_SSH_USER": "deploy", "DEPLOY_SSH_KEY": SSH_KEY,
        }
        patched = mock.patch.dict(os.environ, env)
        patched.start()
        self.addCleanup(patched.stop)
        self.addCleanup(signal.signal, signal.SIGTERM, signal.getsignal(signal.SIGTERM))

    def run_batch(self, at: str = "2026-12-31T15:00", verticals: str = "wine-cooler", on_sleep=None, **inputs) -> int:
        """main() at a Paris date (31/12/2026 is a Thursday), without failing on its exit code."""
        self.api.clock = clock = FakeClock(at)
        clock.on_sleep = on_sleep or clock.on_sleep
        (self.fake / "summary").unlink(missing_ok=True)
        out = io.StringIO()
        with mock.patch.dict(os.environ, {"VERTICALS": verticals} | inputs), contextlib.redirect_stdout(out):
            code = beta_batch.main(clock)
        self.out = out.getvalue()
        self.summary = (self.fake / "summary").read_text()
        self.assertNotIn("erreur inattendue", self.summary)
        return code

    def assert_refused(self, reason: str, **run) -> None:
        self.assertEqual(self.run_batch(**run), 1, self.out)
        self.assertIn(reason, self.summary)
        self.assertIn("## Batch bêta refusé", self.summary)
        self.assertIn("::error title=Batch bêta refusé::", self.out)
        self.assertEqual(self.api.posts, [])

    def log(self, name: str, *lines: str) -> None:
        text = "".join(f"{line}\n" for line in lines)
        if name.endswith(".gz"):
            (self.logs / name).write_bytes(gzip.compress(text.encode()))
        else:
            (self.logs / name).write_text(text)

    @staticmethod
    def end_line(at: str, vertical: str, seconds: int) -> str:
        return (f"{at}+01:00  INFO [batch-1] batch.timings : Batch of vertical {vertical} : end in {seconds} s "
                "(10 products, 2 completed) ; load and classification 1 s, rejected=0")

    # Launch and result

    def test_verticals_run_one_after_the_other_and_the_key_stays_on_the_host(self) -> None:
        self.api.outcomes["freezer"] = {"alerts": [{"severity": "WARN", "rule": "COVERAGE_SHIFT", "message": "a | b\nc"}]}
        self.assertEqual(self.run_batch(verticals="wine-cooler, freezer", ISSUE="GOU-123"), 0)
        self.assertEqual(self.api.posts, ["/batch/wine-cooler?eprelReplay=false", "/batch/freezer?eprelReplay=false"])
        self.assertIn("## Batch bêta réussi", self.summary)
        self.assertIn(f"| wine-cooler | COMPLETED | {COMMIT[:10]} | Batch of vertical wine-cooler : end in 60 s", self.summary)
        self.assertIn("| freezer | WARN | COVERAGE_SHIFT | a \\| b c |", self.summary)
        self.assertIn("- Carte : GOU-123", self.summary)
        self.assertNotIn("non lancées", self.summary)
        self.assertEqual(self.api.keys, {ADMIN_KEY})
        for text in (self.out, self.summary, (self.fake / "argv").read_text()):
            self.assertNotIn(ADMIN_KEY, text)
            self.assertNotIn(SSH_KEY, text)

    def test_eprel_replay_is_an_option_of_the_batch(self) -> None:
        self.assertEqual(self.run_batch(EPREL_REPLAY="true"), 0)
        self.assertEqual(self.api.posts, ["/batch/wine-cooler?eprelReplay=true"])

    def test_rejected_products_are_a_warning(self) -> None:
        end = "Batch of vertical wine-cooler : end in 9 s, rejected="
        # The state counts the products refused after the line.
        for line, state in ((3, 3), (0, 3)):
            self.api.outcomes["wine-cooler"] = {"rejected": state, "endLine": f"{end}{line}"}
            self.assertEqual(self.run_batch(), 0)
            self.assertIn("::warning title=Batch bêta::wine-cooler : 3 produits refusés", self.out)
            self.assertIn("- Avertissement : wine-cooler : 3 produits", self.summary)

    def test_any_other_end_fails_and_lists_the_verticals_not_launched(self) -> None:
        ends = {
            "NOT_INDEXED": {"state": "NOT_INDEXED", "endLine": "", "alerts": [{"rule": "BLOCKING"}]},
            "FAILED [hôte] down": {"state": "FAILED", "endLine": "", "error": "http://10.1.2.3:9200 down"},
            "sans sa ligne": {"endLine": ""},
            "COMPLETED sans": {"endLine": "Batch of vertical tv : end in 9 s, rejected=0"},
        }
        for expected, end in ends.items():
            with self.subTest(expected):
                self.api.posts.clear()
                self.api.outcomes["wine-cooler"] = end
                self.assertEqual(self.run_batch(verticals="wine-cooler,freezer,oven"), 1)
                self.assertIn(expected, self.summary)
                self.assertIn("**Verticales non lancées** : freezer, oven", self.summary)
                self.assertNotIn("10.1.2.3", self.summary + self.out)
                self.assertEqual(len(self.api.posts), 1)
        self.assertIn("## Batch bêta en échec", self.summary)

    # Cuts and restarts

    def test_a_cut_during_the_launch_never_launches_twice(self) -> None:
        for cut in ("before", "after"):
            with self.subTest(cut):
                self.api.posts.clear()
                (self.fake / "cut").write_text(cut)
                self.assertEqual(self.run_batch(), 0)
                self.assertEqual(len(self.api.posts), 1)
                self.assertNotIn("203.0.113.7", self.out)

    @mock.patch.object(beta_batch, "POLL", timedelta(minutes=5))
    def test_a_launch_cut_before_a_limit_is_not_sent_again_after_it(self) -> None:
        self.log("batch-timings.log", self.end_line("2026-12-30T13:10:00.000", "wine-cooler", 20))
        (self.fake / "cut").write_text("before")
        self.assert_refused("attendre le batch complet de 13:00", at="2026-12-31T12:41")
        self.assertIn("**Verticales non lancées** : wine-cooler", self.summary)

    def test_a_run_cancelled_during_the_launch_does_not_call_it_not_launched(self) -> None:
        (self.fake / "cut").write_text("after")
        self.assertEqual(self.run_batch(on_sleep=lambda: signal.raise_signal(signal.SIGTERM)), 1)
        self.assertIn("| wine-cooler | lancement incertain |", self.summary)
        self.assertNotIn("non lancées", self.summary)

    def test_a_restart_between_two_verticals_does_not_fail_the_run(self) -> None:
        def deferred_restart() -> None:
            if self.api.last_run["state"] == "COMPLETED" and self.api.commit == COMMIT:
                self.api.commit, self.api.last_run = "b" * 40, {"state": "IDLE"}
                self.api.down_until = self.api.clock.now() + timedelta(minutes=2)

        self.assertEqual(self.run_batch(verticals="wine-cooler,freezer", on_sleep=deferred_restart), 0)
        self.assertIn("| freezer | COMPLETED | bbbbbbbbbb |", self.summary)

    def test_a_short_outage_is_read_again(self) -> None:
        self.api.minutes["wine-cooler"] = 3
        start = datetime(2026, 12, 31, 14, 0, tzinfo=timezone.utc)

        def outage() -> None:
            self.api.down_until = start + timedelta(minutes=2)

        self.assertEqual(self.run_batch(on_sleep=outage), 0)

    @mock.patch.object(beta_batch, "POLL", timedelta(minutes=1))
    def test_a_long_outage_and_a_restart_fail_without_endless_loop(self) -> None:
        self.api.down_until = datetime(2027, 1, 2, tzinfo=timezone.utc)
        self.assertEqual(self.run_batch(), 1)
        self.assertIn("HTTP 503 de l'api bêta depuis 10 min", self.summary)

        self.api.down_until = None
        self.api.restart_during = "wine-cooler"
        self.log("batch-timings.log", self.end_line("2026-12-31T15:01:00.000", "wine-cooler", 55))
        self.assertEqual(self.run_batch(verticals="wine-cooler,freezer"), 1)
        self.assertIn("runId inconnu de l'api", self.summary)
        self.assertIn("a pourtant : Batch of vertical wine-cooler : end in 55 s", self.summary)
        self.assertIn("| wine-cooler | issue inconnue |", self.summary)

    def test_unreadable_timings_are_a_warning_and_leave_a_lost_batch_unknown(self) -> None:
        (self.logs / "batch-timings.log").unlink()
        self.assertEqual(self.run_batch(), 0)
        self.assertIn("- Avertissement : journal des durées illisible sur l'hôte bêta : 45 min comptées", self.summary)
        self.api.restart_during = "wine-cooler"
        self.assertEqual(self.run_batch(), 1)
        self.assertIn("Journal des durées illisible : issue du batch inconnue", self.summary)
        self.assertNotIn("Aucune ligne de fin", self.summary)
        (self.logs / "batch-timings.log").touch()
        self.assertEqual(self.run_batch(), 1)
        self.assertIn("Aucune ligne de fin au journal", self.summary)
        self.assertNotIn("Avertissement", self.summary)

    def test_api_texts_lose_the_addresses_and_keep_the_rest(self) -> None:
        texts = {
            "connect to BETA.invalid failed": "connect to [hôte] failed",
            "http://es.internal:9200/products down": "[hôte]/products down",
            "es-node:9200, 10.1.2.3:9300 and 10.1.2.3": "[hôte], [hôte] and [hôte]",
            "/[2001:db8::1]:9200 fe80::1%eth0 ::1": "/[[hôte]]:9200 [hôte]%eth0 [hôte]",
            "/2001:db8:0:0:0:0:0:1:9200 ::ffff:10.1.2.3": "/[hôte] [hôte]",
        }
        for text, expected in texts.items():
            self.assertEqual(beta_batch.clean(text), expected)
        for text in ("Batch of vertical tv : end in 60 s ; load 1 s, rejected=0", "2026-12-31T15:00:00.123Z", "at 12:45:00",
                     "Foo::bar 3: 4", "score 12.5 -> 13.1"):
            self.assertEqual(beta_batch.clean(text), text)

    @mock.patch.object(beta_batch, "POLL", timedelta(minutes=5))
    def test_a_batch_without_end_stops_at_the_budget_of_the_run(self) -> None:
        self.api.minutes["wine-cooler"] = 10_000
        self.assertEqual(self.run_batch(), 1)
        self.assertIn("durée maximale du run atteinte (285 min)", self.summary)

    def test_a_cancelled_run_still_writes_its_summary(self) -> None:
        self.assertEqual(self.run_batch(on_sleep=lambda: signal.raise_signal(signal.SIGTERM)), 1)
        self.assertIn("## Batch bêta interrompu", self.summary)
        self.assertIn("| wine-cooler | issue inconnue |", self.summary)

    # Checks

    def test_inputs_out_of_pattern_are_refused(self) -> None:
        bad = [{"verticals": value} for value in ("", "tv,", "TV", "tv;id", "tv$(id)", "../tv", "tv\nid", "tv,tv")]
        bad += [{"REFERENCE_SOURCE": "x'y"}, {"EPREL_REPLAY": "yes"}, {"EXPECTED_SHA": "main"}, {"EXPECTED_SHA": "abc"},
                {"ISSUE": "GOU-1 x"}]
        for inputs in bad:
            with self.subTest(inputs):
                self.assert_refused("", **inputs)
        self.assertEqual((self.fake / "argv").read_text(), "")

    def test_another_host_is_refused(self) -> None:
        for name in ("nudger-prod", "nudger-beta2", ""):
            with self.subTest(name):
                (self.fake / "hostname").write_text(name + "\n")
                self.assert_refused("l'hôte distant n'est pas NUDGER-BETA")
        self.assertEqual(self.api.keys, set())

    def test_the_running_code_must_contain_the_expected_sha(self) -> None:
        self.assert_refused("SHA attendu inconnu du dépôt", EXPECTED_SHA="abcdef1")
        for relation in ("behind", "diverged"):
            (self.fake / "compare").write_text(relation)
            self.assert_refused("ne contient pas abcdef1", EXPECTED_SHA="abcdef1")
        self.assertIn(f"compare/abcdef1...{COMMIT}", (self.fake / "argv").read_text())
        for relation in ("ahead", "identical"):
            (self.fake / "compare").write_text(relation)
            self.assertEqual(self.run_batch(EXPECTED_SHA="abcdef1"), 0)

    def test_an_api_without_the_status_route_is_refused(self) -> None:
        self.api.status_route = False
        for self.api.old_status in (405, 404):
            self.assert_refused("GOU-5867")

    def test_a_running_batch_and_an_unknown_vertical_are_refused(self) -> None:
        self.api.running = "scheduled full batch"
        self.assert_refused("un batch tourne déjà en bêta : scheduled full batch")
        self.api.running = None
        self.assertEqual(self.run_batch(verticals="unknown"), 1)
        self.assertIn("HTTP 404", self.summary)
        self.assertIn("**Verticales non lancées** : unknown", self.summary)

    def test_a_batch_that_takes_the_place_between_check_and_launch_is_a_refusal(self) -> None:
        self.api.launch = lambda path: (409, None)
        self.assertEqual(self.run_batch(), 1)
        self.assertIn("## Batch bêta refusé", self.summary)
        self.assertIn("409", self.summary)

    def test_hours(self) -> None:
        line = self.end_line("2026-12-30T13:10:00.000", "wine-cooler", 20)
        self.log("batch-timings.log", line)
        refused = {
            "2026-12-31T12:45": "le batch complet de 13:00", "2026-12-31T13:04": "le batch complet de 13:00",
            "2026-12-31T19:45": "le batch complet de 20:00", "2027-01-03T20:04": "le batch complet de 20:00",
            "2026-12-31T23:00": "l'import des flux de 23:13", "2026-12-31T23:19": "l'import des flux de 23:13",
        }
        for at, reason in refused.items():
            with self.subTest(at):
                self.assert_refused(reason, at=at)
        # 20 s known, 30 s expected: fits at 12:44, and on Friday 1 January at 19:45, without evening batch.
        for at in ("2026-12-31T12:44", "2026-12-31T13:05", "2026-12-31T20:05", "2027-01-01T19:45", "2027-01-02T19:45"):
            with self.subTest(at):
                self.assertEqual(self.run_batch(at=at), 0, self.summary)

    def test_the_night_waits_for_the_end_of_the_feed_import(self) -> None:
        self.api.queue = [{"datasourceConfigName": "a.yml"}]
        self.assert_refused("import des flux en cours : 1 en file, 0 en lecture", at="2027-01-01T00:10")
        self.api.queue, self.api.feeds = [], [{"lastRead": {"startedAt": 1}}, {"lastRead": {"outcome": "OK"}}, {}]
        self.assert_refused("import des flux en cours : 0 en file, 1 en lecture", at="2026-12-31T23:30")
        # The feeds read again in the afternoon do not refuse a batch.
        self.assertEqual(self.run_batch(at="2026-12-31T18:40"), 0)
        self.api.feeds = []
        self.assertEqual(self.run_batch(at="2027-01-01T00:10"), 0)

    def test_limits_follow_paris_time_in_summer_and_winter(self) -> None:
        def limit(utc: str) -> str:
            return beta_batch.next_limit(datetime.fromisoformat(utc)).strftime("%d %H:%M")

        self.assertEqual(limit("2026-12-31T09:00+00:00"), "31 11:45")
        self.assertEqual(limit("2026-07-01T09:00+00:00"), "01 10:45")
        self.assertEqual(limit("2026-12-31T12:30+00:00"), "31 18:45")
        self.assertEqual(limit("2027-01-01T12:30+00:00"), "01 22:00")
        self.assertEqual(limit("2026-12-31T22:30+00:00"), "01 11:45")
        # Night of the change to summer time: the limit of 12:45 is one hour closer.
        self.assertEqual(limit("2027-03-27T23:30+00:00"), "28 10:45")

    def test_the_expected_end_uses_the_last_known_duration(self) -> None:
        self.log("batch-timings.log.2026-12-29.10.gz", self.end_line("2026-12-29T13:10:00.000", "laptop", 9000))
        self.log("batch-timings.log.2026-12-30.2.gz", self.end_line("2026-12-30T13:10:00.000", "laptop", 1800))
        self.log("batch-timings.log", self.end_line("2026-12-31T13:10:00.000", "tv", 60))
        self.assertEqual(self.run_batch(at="2026-12-31T19:00", verticals="laptop"), 0, self.summary)  # 1800 s + 50 %
        self.api.posts.clear()
        self.assert_refused("fin prévue à 31/12 19:46, après la limite de 31/12 19:45", at="2026-12-31T19:01", verticals="laptop")
        self.assert_refused("fin prévue à 31/12 19:46", at="2026-12-31T19:01", verticals="oven")  # unknown: 45 min
        self.assert_refused("fin prévue à 31/12 19:55", at="2026-12-31T19:00", verticals="laptop",
                            REFERENCE_SOURCE="tco-certified")
        self.assert_refused("fin prévue à 31/12 20:15", at="2026-12-31T19:00", verticals="laptop", EPREL_REPLAY="true")
        self.assert_refused("fin prévue à 31/12 19:46", at="2026-12-31T19:00", verticals="laptop,tv")

    @mock.patch.object(beta_batch, "POLL", timedelta(minutes=1))
    def test_a_vertical_without_time_left_is_not_launched(self) -> None:
        self.api.minutes["wine-cooler"] = 60
        self.assertEqual(self.run_batch(at="2026-12-31T18:10", verticals="wine-cooler,oven"), 1)
        self.assertEqual(self.api.posts, ["/batch/wine-cooler?eprelReplay=false"])
        self.assertIn("## Batch bêta arrêté", self.summary)
        self.assertIn("| wine-cooler | COMPLETED |", self.summary)
        self.assertIn("**Verticales non lancées** : oven", self.summary)

    # Projection

    def test_the_projection_runs_before_the_batch_and_is_checked_by_a_dry_run(self) -> None:
        old = {"dryRun": False, "startedAt": "2026-12-28T17:00:00Z", "error": "old failure"}
        self.api.source["lastReports"] = [old]
        self.assertEqual(self.run_batch(verticals="laptop", REFERENCE_SOURCE="tco-certified"), 0)
        self.assertEqual(self.api.posts, ["/reference-datasets/tco-certified/project?dryRun=false",
                                          "/reference-datasets/tco-certified/project?dryRun=true",
                                          "/batch/laptop?eprelReplay=false"])
        self.assertRegex(self.summary, r"\| False \| 2026-12-31T14:00:00.000Z \| .* \| 12 \| aucune \| aucune \|")
        self.assertRegex(self.summary, r"\| True \| .* \| 0 \| aucune \| aucune \|")
        self.assertNotIn("old failure", self.summary)
        self.assertIn("contrôle l'état de la source, pas ce que le batch relit", self.summary)

        self.api.reports[True] = {"modifiedProducts": 4}
        self.assertEqual(self.run_batch(verticals="laptop", REFERENCE_SOURCE="tco-certified"), 0)
        self.assertIn("::warning title=Batch bêta::le passage à blanc après la projection annonce encore 4 fiches", self.out)

    def test_a_projection_without_clean_report_launches_no_batch(self) -> None:
        cases = {
            "sans rapport": None,
            "en échec : IOException": {"error": "IOException: x"},
            "en échec : too few rows": {"import": {"abortReason": "too few rows"}},
        }
        for reason, report in cases.items():
            with self.subTest(reason):
                self.api.posts.clear()
                self.api.reports[False] = report
                self.assertEqual(self.run_batch(REFERENCE_SOURCE="tco-certified"), 1)
                self.assertIn(reason, self.summary)
                self.assertIn("**Verticales non lancées** : wine-cooler", self.summary)
                self.assertEqual(len(self.api.posts), 1)
        self.api.stuck = True
        with mock.patch.object(beta_batch, "POLL", timedelta(minutes=5)):
            self.assertEqual(self.run_batch(REFERENCE_SOURCE="tco-certified"), 1)
        self.assertIn("pas finie après 60 min", self.summary)

    def test_a_cut_during_the_projection_never_launches_it_twice(self) -> None:
        (self.fake / "cut").write_text("after")
        self.assertEqual(self.run_batch(REFERENCE_SOURCE="tco-certified"), 0)
        self.assertEqual(len(self.api.posts), 3)

    def test_no_batch_starts_during_a_projection_of_any_source(self) -> None:
        for state in ("QUEUED", "RUNNING"):
            self.api.other["state"] = state
            self.assert_refused(f"projection en cours en bêta : brand-bosch ({state})")
        self.assert_refused("projection en cours en bêta : brand-bosch", REFERENCE_SOURCE="tco-certified")

    def test_a_projection_that_starts_during_the_run_stops_it_before_the_next_launch(self) -> None:
        def projection() -> None:
            self.api.other["state"] = "RUNNING"

        self.assertEqual(self.run_batch(verticals="wine-cooler,freezer", on_sleep=projection), 1)
        self.assertEqual(self.api.posts, ["/batch/wine-cooler?eprelReplay=false"])
        self.assertIn("projection en cours en bêta : brand-bosch", self.summary)
        self.assertIn("**Verticales non lancées** : freezer", self.summary)

    def test_a_launch_cut_before_a_projection_is_not_sent_again_during_it(self) -> None:
        def projection() -> None:
            self.api.other["state"] = "RUNNING"

        (self.fake / "cut").write_text("before")
        self.assert_refused("projection en cours en bêta : brand-bosch", on_sleep=projection)

    def test_a_source_unknown_disabled_or_busy_is_refused(self) -> None:
        self.assert_refused("source de référence inconnue", REFERENCE_SOURCE="tco")
        self.api.source["enabled"] = False
        self.assert_refused("désactivée en bêta", REFERENCE_SOURCE="tco-certified")
        self.api.source |= {"enabled": True, "state": "RUNNING"}
        self.api.stuck = True
        self.assert_refused("projection en cours en bêta : tco-certified (RUNNING)", REFERENCE_SOURCE="tco-certified")


if __name__ == "__main__":
    unittest.main()
