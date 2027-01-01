#!/usr/bin/env python3
"""Beta batch on demand (GOU-5868): checks, optional projection, one batch per vertical, run summary.

Run by .github/workflows/betaBatch.yml. Procedure and limits: docs/operations/beta-batch.md.

Every call to the api is one short SSH command on the beta host, which checks the host name first and reads the admin
key there: the key goes from its file to the stdin of the remote curl, never to GitHub, an argument or a log. The batch
runs in the api, so an SSH cut never stops it. A GET is tried again; a POST only once the api shows it got nothing.

Logs and summaries of this public repository are public: no ssh message is printed, and the texts of the api go through
clean().
"""

from __future__ import annotations

import json
import os
import re
import signal
import subprocess
import sys
import tempfile
import time as time_module
from dataclasses import dataclass, field
from datetime import datetime, time, timedelta, timezone
from ipaddress import IPv6Address
from pathlib import Path
from zoneinfo import ZoneInfo

PARIS = ZoneInfo("Europe/Paris")
EVERY_DAY = frozenset(range(7))
SUNDAY_TO_THURSDAY = frozenset({6, 0, 1, 2, 3})
# Start and end of each refusal, Paris time. Each one ends a few minutes after the scheduled start: from then on, the
# api itself says what runs (`running` of the batch, queue and journal of the feeds).
CLOSED = (
    (time(12, 45), time(13, 5), EVERY_DAY, "le batch complet de 13:00"),
    (time(19, 45), time(20, 5), SUNDAY_TO_THURSDAY, "le batch complet de 20:00"),
    (time(23, 0), time(23, 20), EVERY_DAY, "l'import des flux de 23:13"),
)

UNKNOWN_DURATION = timedelta(minutes=45)
DURATION_FACTOR = 1.5
# Both passes of tco-certified (write, then dry run) took about 4 min in all: 10 min leaves room for a queued pass.
PROJECTION_MARGIN = timedelta(minutes=10)
# The passes run one at a time: one queued behind a long pass must not hold the run for hours.
PROJECTION_WAIT = timedelta(minutes=60)
# Not measured alone. The 10 verticals took 5 h 51 on the beta day with the most EPREL searches, 1 h 13 on the lightest:
# 28 min more per vertical.
EPREL_MARGIN = timedelta(minutes=30)
# Under the timeout-minutes of the workflow (300), so that the script ends by itself and writes its summary.
RUN_BUDGET = timedelta(minutes=285)
# Longest silence of the api or of SSH accepted: a restart of the api takes a few minutes.
OUTAGE = timedelta(minutes=10)
# The deferred restart of the api looks at the batch marker every 60 s: a short interval reads the final state before it.
POLL = timedelta(seconds=10)
# Between two verticals: that restart, if one waits, happens here and not at the start of the next batch.
BETWEEN_VERTICALS = timedelta(seconds=70)

ID = re.compile(r"[a-z0-9]+(?:-[a-z0-9]+)*")
SHA = re.compile(r"[0-9a-f]{7,40}")
FULL_SHA = re.compile(r"[0-9a-f]{40}")
ISSUE = re.compile(r"GOU-[0-9]{1,6}")
TIMING = re.compile(r"(\S+) .*? : (Batch of vertical (\S+) : end in ([0-9]+) s\b.*)")

WRONG_HOST, NO_KEY, NO_TIMINGS = 90, 91, 93
GUARD = f"""[ "$(uname -n | cut -d. -f1 | tr '[:lower:]' '[:upper:]')" = NUDGER-BETA ] || exit {WRONG_HOST}
"""
CALL = GUARD + f"""key=/etc/open4goods/secrets/api/admin-key
[ -s "$key" ] && [ -r "$key" ] || exit {NO_KEY}
date -u +%Y-%m-%dT%H:%M:%SZ
{{ printf 'Authorization: '; tr -d '\\r\\n' < "$key"; echo; }} \\
  | curl -sS --max-time 60 -X @METHOD@ -H @- -w '\\n%{{http_code}}' 'http://127.0.0.1:8081@PATH@'
"""
TIMINGS = GUARD + f"""for f in /opt/open4goods/logs/batch-timings.log*; do [ -r "$f" ] || exit {NO_TIMINGS}; done
for f in /opt/open4goods/logs/batch-timings.log*; do zcat -f "$f"; done 2>/dev/null \\
  | grep -E ' : Batch of vertical [a-z0-9-]+ : end in [0-9]+ s' || true
"""


class Refusal(Exception):
    """A check says no: nothing more is launched."""


class Failure(Exception):
    """Something launched did not end as expected, or its outcome is unknown."""


class TimingsUnreadable(Failure):
    """batch-timings.log cannot be read on the host: no duration, no end line."""


class Unreachable(Exception):
    """No usable answer from the host or the api: worth another try for a read."""


def without_ipv6(match: re.Match) -> str:
    # Java can write the port after an address without brackets.
    for address in (match[0], match[0].rpartition(":")[0]):
        try:
            IPv6Address(address)
            return "[hôte]"
        except ValueError:
            pass
    return match[0]


def clean(text: object) -> str:
    """One line of api text, without markup nor address: URL, IP, name with a port, name of the beta secret."""
    line = " ".join(str(text).split())
    secret = os.environ.get("DEPLOY_SSH_HOST")
    if secret:
        line = re.sub(re.escape(secret), "[hôte]", line, flags=re.IGNORECASE)
    line = re.sub(r"https?://[^\s/]+", "[hôte]", line)
    line = re.sub(r"(?<![\w:.])[0-9A-Fa-f]*:[0-9A-Fa-f:]*:[0-9A-Fa-f:.]*(?!\w)", without_ipv6, line)
    line = re.sub(r"\b\d{1,3}(?:\.\d{1,3}){3}\b(?::\d+)?|(?<![\w.-])[A-Za-z][\w.-]*:\d{4,5}\b", "[hôte]", line)
    line = line.replace("<", "&lt;").replace("|", "\\|")
    return line if len(line) <= 500 else line[:500] + "..."


def instant(text: str) -> datetime:
    return datetime.fromisoformat(text)


def paris(moment: datetime) -> str:
    return moment.astimezone(PARIS).strftime("%d/%m %H:%M")


def closed_window(now: datetime) -> str | None:
    """What the launches wait for at this hour, None when they are open."""
    local = now.astimezone(PARIS)
    for start, end, days, what in CLOSED:
        if local.weekday() in days and start <= local.time() < end:
            return what
    return None


def next_limit(now: datetime) -> datetime:
    """The next hour at which a launched batch must be over (UTC: two dates of one zone compare by wall time)."""
    today = now.astimezone(PARIS).date()
    starts = (
        datetime.combine(day, start, PARIS).astimezone(timezone.utc)
        for day in (today, today + timedelta(days=1))
        for start, _, days, _ in CLOSED
        if day.weekday() in days
    )
    return min(start for start in starts if start > now)


def feed_import_hours(now: datetime) -> bool:
    """From the feed import to the next batch of 13:00, whose hours the import never delays."""
    local = now.astimezone(PARIS).time()
    return local >= time(23, 0) or local < time(12, 45)


def timing_lines(log: str) -> list[tuple[datetime, str, int, str]]:
    """The `end in N s` lines, oldest first: date, vertical, seconds, message."""
    lines = []
    for line in log.splitlines():
        match = TIMING.fullmatch(line)
        if match:
            lines.append((instant(match[1]), match[3], int(match[4]), match[2]))
    return sorted(lines)


def forecast(vertical: str, lines: list[tuple[datetime, str, int, str]], eprel_replay: bool) -> timedelta:
    known = [seconds for _, name, seconds, _ in lines if name == vertical]
    expected = timedelta(seconds=known[-1] * DURATION_FACTOR) if known else UNKNOWN_DURATION
    return expected + (EPREL_MARGIN if eprel_replay else timedelta())


@dataclass(frozen=True)
class Inputs:
    verticals: tuple[str, ...]
    source: str
    eprel_replay: bool
    expected_sha: str
    issue: str

    @staticmethod
    def read(env: dict[str, str]) -> Inputs:
        """The inputs of the run, refused unless they match a strict pattern: they reach a remote command."""
        verticals = tuple(name.strip(" ") for name in env.get("VERTICALS", "").split(","))
        for name in verticals:
            if not ID.fullmatch(name) or len(name) > 64:
                raise Refusal("`verticals` : liste d'identifiants séparés par des virgules (minuscules, chiffres, tirets)")
        if len(set(verticals)) != len(verticals):
            raise Refusal("`verticals` : une verticale est donnée deux fois")
        source = env.get("REFERENCE_SOURCE", "")
        if source and (not ID.fullmatch(source) or len(source) > 64):
            raise Refusal("`reference_source` : un identifiant (minuscules, chiffres, tirets)")
        replay = env.get("EPREL_REPLAY", "") or "false"
        if replay not in ("true", "false"):
            raise Refusal("`eprel_replay` : true ou false")
        sha = env.get("EXPECTED_SHA", "")
        if sha and not SHA.fullmatch(sha):
            raise Refusal("`expected_sha` : 7 à 40 caractères hexadécimaux minuscules")
        issue = env.get("ISSUE", "")
        if issue and not ISSUE.fullmatch(issue):
            raise Refusal("`issue` : une carte de la forme GOU-123")
        return Inputs(verticals, source, replay == "true", sha, issue)


class Clock:
    def now(self) -> datetime:
        return datetime.now(timezone.utc)

    def sleep(self, duration: timedelta) -> None:
        time_module.sleep(duration.total_seconds())


@dataclass(frozen=True)
class Answer:
    at: datetime
    """Clock of the host just before the call."""
    status: int
    body: str

    def json(self):
        try:
            return json.loads(self.body)
        except ValueError:
            raise Failure("réponse illisible de l'api bêta (JSON attendu)") from None


class Host:
    """The beta host, through one SSH command per call."""

    def __init__(self, target: str, key: str, folder: Path) -> None:
        identity = folder / "id"
        identity.touch(mode=0o600)
        identity.write_text(key + "\n", encoding="utf-8")
        self.command = [
            "ssh", "-i", str(identity), "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
            "-o", "ServerAliveInterval=15", "-o", "ServerAliveCountMax=4", "-o", "StrictHostKeyChecking=accept-new",
            "-o", f"UserKnownHostsFile={folder / 'known_hosts'}", target,
        ]

    def run(self, script: str) -> str:
        try:
            done = subprocess.run([*self.command, script], stdin=subprocess.DEVNULL, capture_output=True, text=True,
                                  errors="replace", timeout=120, check=False)
        except subprocess.TimeoutExpired:
            raise Unreachable("SSH sans réponse") from None
        if done.returncode == WRONG_HOST:
            raise Refusal("l'hôte distant n'est pas NUDGER-BETA")
        if done.returncode == NO_KEY:
            raise Failure("clé admin de l'api absente ou illisible sur l'hôte bêta")
        if done.returncode == NO_TIMINGS:
            raise TimingsUnreadable("journal des durées illisible sur l'hôte bêta")
        if done.returncode == 255:
            raise Unreachable("coupure SSH")
        if done.returncode != 0:
            raise Unreachable("l'api bêta ne répond pas")
        return done.stdout

    def call(self, method: str, path: str) -> Answer:
        out = self.run(CALL.replace("@METHOD@", method).replace("@PATH@", path))
        try:
            at, rest = out.split("\n", 1)
            body, status = rest.rsplit("\n", 1)
            return Answer(instant(at), int(status), body)
        except ValueError:
            raise Unreachable("réponse tronquée") from None


@dataclass
class Row:
    """What the summary says of one launched vertical."""

    vertical: str
    commit: str
    outcome: str = "lancement incertain"
    line: str = ""
    alerts: list[dict] = field(default_factory=list)


class BetaBatch:
    def __init__(self, inputs: Inputs, host: Host, repository: str, clock: Clock) -> None:
        self.inputs, self.host, self.repository, self.clock = inputs, host, repository, clock
        self.deadline = clock.now() + RUN_BUDGET
        self.commit = ""
        self.checked = ""
        self.launched = False
        self.passes: list[dict] = []
        self.rows: list[Row] = []
        self.warnings: list[str] = []

    # Reads

    def retry(self, read):
        """The result of a read, tried again while the host or the api does not answer, OUTAGE at most."""
        since = self.clock.now()
        while True:
            try:
                return read()
            except Unreachable as cut:
                if self.clock.now() - since >= OUTAGE:
                    raise Failure(f"{cut} depuis {minutes(OUTAGE)}") from None
                print(f"{cut}, nouvel essai", flush=True)
                self.pause()

    def pause(self) -> None:
        if self.clock.now() >= self.deadline:
            raise Failure(f"durée maximale du run atteinte ({minutes(RUN_BUDGET)}) ; un batch lancé continue dans l'api")
        self.clock.sleep(POLL)

    def get(self, path: str) -> Answer:
        def read() -> Answer:
            answer = self.host.call("GET", path)
            if answer.status >= 500:
                raise Unreachable(f"HTTP {answer.status} de l'api bêta")
            return answer

        answer = self.retry(read)
        # 405 before GOU-5867: POST /batch/{vertical} already matched this path.
        if path == "/batch/status" and answer.status in (404, 405):
            raise Refusal("l'api bêta en marche n'a pas encore `GET /batch/status` (GOU-5867)")
        if answer.status != 200:
            raise Failure(f"GET {path} : HTTP {answer.status}")
        return answer

    def status(self) -> tuple[dict, datetime]:
        answer = self.get("/batch/status")
        status = answer.json()
        if not FULL_SHA.fullmatch(str(status.get("commit", ""))):
            raise Failure("GET /batch/status ne donne pas le SHA de l'api en marche")
        self.commit = status["commit"]
        return status, answer.at

    def source(self) -> tuple[dict, datetime]:
        answer = self.get("/reference-datasets")
        for source in answer.json():
            if source.get("id") == self.inputs.source:
                return source, answer.at
        raise Refusal(f"source de référence inconnue de l'api bêta : {self.inputs.source}")

    # Checks

    def check(self, needed: timedelta) -> tuple[dict, datetime]:
        """The four checks before a launch: code that runs, free place, no projection, end before the next limit."""
        status, at = self.status()
        self.check_commit()
        if status.get("running"):
            raise Refusal(f"un batch tourne déjà en bêta : {clean(status['running'])}")
        self.check_projections()
        self.check_time(needed)
        return status, at

    def check_projections(self) -> None:
        """No pass of any reference source: it writes whole products, like a batch, so that one can erase the other. The
        api only waits for what was queued before the batch (GOU-5867)."""
        busy = [clean(f"{source.get('id')} ({source.get('state')})") for source in self.get("/reference-datasets").json()
                if source.get("state") != "IDLE"]
        if busy:
            raise Refusal(f"projection en cours en bêta : {', '.join(busy)}")

    def check_commit(self) -> None:
        expected = self.inputs.expected_sha
        if not expected or self.checked == self.commit:
            return

        def compare() -> str:
            path = f"repos/{self.repository}/compare/{expected}...{self.commit}?per_page=1"
            done = subprocess.run(["gh", "api", path, "--jq", ".status"], capture_output=True, text=True, check=False)
            if done.returncode != 0:
                if "HTTP 404" in done.stderr:
                    raise Refusal(f"SHA attendu inconnu du dépôt : {expected}")
                raise Unreachable("l'API GitHub ne répond pas")
            return done.stdout.strip()

        if self.retry(compare) not in ("ahead", "identical"):
            raise Refusal(f"l'api bêta en marche ({self.commit[:10]}) ne contient pas {expected}")
        self.checked = self.commit

    def check_time(self, needed: timedelta) -> None:
        if feed_import_hours(self.clock.now()):
            queued = len(self.get("/feed/queue").json())
            feeds = self.get("/feeds/reads").json().get("feeds", [])
            reading = sum(1 for feed in feeds if feed.get("lastRead") and not feed["lastRead"].get("outcome"))
            if queued or reading:
                raise Refusal(f"import des flux en cours : {queued} en file, {reading} en lecture")
        now = self.clock.now()
        waited = closed_window(now)
        if waited:
            raise Refusal(f"aucun lancement à {paris(now)}, heure de Paris : attendre {waited}")
        end, limit = now + needed, next_limit(now)
        print(f"Fin prévue : {paris(end)}, limite {paris(limit)}", flush=True)
        if end > limit:
            raise Refusal(f"fin prévue à {paris(end)}, après la limite de {paris(limit)}, heure de Paris")
        if end > self.deadline:
            raise Refusal(f"fin prévue à {paris(end)}, après la durée maximale du run ({paris(self.deadline)})")

    # Launches

    def post(self, path: str, started, needed: timedelta) -> dict:
        """Launches once. After a cut, `started` reads from the api what the POST launched, None for nothing: the code, the
        projections and the time are then checked again, since these reads can last."""
        for attempt in range(3):
            try:
                answer = self.host.call("POST", path)
            except Unreachable as cut:
                print(f"{cut} pendant le lancement, relecture de l'état", flush=True)
                self.pause()
                found = started()
                if found is not None:
                    self.launched = True
                    return found
                self.check_commit()
                self.check_projections()
                self.check_time(needed)
                continue
            if answer.status == 202:
                self.launched = True
                return answer.json() if answer.body.strip() else {}
            if answer.status == 409:
                found = started() if attempt else None
                if found is not None:
                    self.launched = True
                    return found
                raise Refusal("l'api bêta répond 409 : un autre traitement a pris la place")
            if answer.status in (400, 404):
                raise Refusal(f"identifiant inconnu ou refusé par l'api bêta : POST {path}, HTTP {answer.status}")
            raise Failure(f"POST {path} : HTTP {answer.status}")
        raise Failure("lancement impossible après 3 essais")

    def project(self, dry_run: bool, needed: timedelta) -> dict:
        """One pass of the reference source, up to its report."""
        source, since = self.source()
        if source.get("enabled") is not True:
            raise Refusal(f"source {self.inputs.source} désactivée en bêta")
        if source.get("state") != "IDLE":
            raise Refusal(f"une passe de {self.inputs.source} est déjà en cours")

        def new_report(entry: dict) -> dict | None:
            return next((report for report in entry.get("lastReports", [])
                         if report.get("dryRun") is dry_run and instant(report["startedAt"]) >= since), None)

        def started() -> dict | None:
            entry, _ = self.source()
            return {} if entry.get("state") != "IDLE" or new_report(entry) else None

        flag = "true" if dry_run else "false"
        self.post(f"/reference-datasets/{self.inputs.source}/project?dryRun={flag}", started, needed)
        print(f"Projection {self.inputs.source} lancée (dryRun={flag})", flush=True)
        launched_at = self.clock.now()
        while True:
            self.pause()
            entry, _ = self.source()
            if entry.get("state") != "IDLE":
                if self.clock.now() - launched_at >= PROJECTION_WAIT:
                    raise Failure(f"projection {self.inputs.source} pas finie après {minutes(PROJECTION_WAIT)}")
                continue
            report = new_report(entry)
            if report is None:
                raise Failure(f"projection {self.inputs.source} sans rapport : l'api a sans doute redémarré")
            self.passes.append(report)
            # A pass the api refuses or stops before any write has no `error`, only the abort reason of its import.
            error = report.get("error") or report.get("import", {}).get("abortReason")
            if error:
                raise Failure(f"projection {self.inputs.source} en échec : {clean(error)}")
            return report

    def batch(self, vertical: str, needed: timedelta) -> None:
        """The batch of one vertical, up to its final state."""
        status, since = self.check(needed)
        before = (status.get("lastRun") or {}).get("runId")

        def started() -> dict | None:
            last = self.status()[0].get("lastRun") or {}
            ours = last.get("runId") not in (None, before) and last.get("vertical") == vertical
            return last if ours and instant(last["startedAt"]) >= since else None

        flag = "true" if self.inputs.eprel_replay else "false"
        # The row comes first: a run cancelled during the POST must not list this vertical as not launched.
        row = Row(vertical, self.commit)
        self.rows.append(row)
        try:
            run_id = self.post(f"/batch/{vertical}?eprelReplay={flag}", started, needed).get("runId")
        except Refusal:
            self.rows.remove(row)
            raise
        row.commit, row.outcome = self.commit, "issue inconnue"
        if not run_id:
            raise Failure(f"{vertical} : lancement accepté sans runId")
        print(f"{vertical} : batch lancé, runId {clean(run_id)}", flush=True)
        while True:
            self.pause()
            last = self.status()[0].get("lastRun") or {}
            if last.get("runId") != run_id:
                raise Failure(f"{vertical} : runId inconnu de l'api, qui a sans doute redémarré.{self.trace(vertical, since)}")
            if last.get("state") != "RUNNING":
                break
        self.close(row, last)

    def close(self, row: Row, last: dict) -> None:
        state = str(last.get("state"))
        row.outcome, row.line, row.alerts = clean(state), clean(last.get("endLine", "")), last.get("alerts") or []
        end = re.fullmatch(rf"Batch of vertical {row.vertical} : end in [0-9]+ s\b.*\brejected=([0-9]+)",
                           str(last.get("endLine", "")).strip())
        if state != "COMPLETED":
            raise Failure(f"{row.vertical} : {row.outcome} {clean(last.get('error', ''))}".strip())
        if not end:
            raise Failure(f"{row.vertical} : COMPLETED sans sa ligne `end in ... rejected=N`")
        print(row.line, flush=True)
        # The count of the state comes later than the one of the line, once the products are written: it can be higher.
        refused = max(int(end[1]), last.get("rejected") or 0)
        if refused:
            self.warnings.append(f"{row.vertical} : {refused} produits refusés par Elasticsearch (rejected)")

    def trace(self, vertical: str, since: datetime) -> str:
        """What batch-timings.log, which survives a restart, says of a batch whose state is lost."""
        try:
            lines = timing_lines(self.host.run(TIMINGS))
        except (Unreachable, Failure):
            return " Journal des durées illisible : issue du batch inconnue"
        ends = [line for at, name, _, line in lines if name == vertical and at >= since]
        return f" Le journal des durées a pourtant : {clean(ends[-1])}" if ends else " Aucune ligne de fin au journal"

    def run(self) -> None:
        inputs = self.inputs
        try:
            lines = timing_lines(self.retry(lambda: self.host.run(TIMINGS)))
        except TimingsUnreadable as unreadable:
            lines = []
            self.warnings.append(f"{unreadable} : {minutes(UNKNOWN_DURATION)} comptées par verticale")
        needed = {vertical: forecast(vertical, lines, inputs.eprel_replay) for vertical in inputs.verticals}
        for vertical, duration in needed.items():
            print(f"{vertical} : {minutes(duration)} prévues", flush=True)
        total = sum(needed.values(), PROJECTION_MARGIN if inputs.source else timedelta())
        self.check(total)
        if inputs.source:
            # The dry run checks the state of the source (records left to project), not what the batch will read. The api
            # does that: each batch on demand first waits for the queued products, then refreshes the index (GOU-5867).
            self.project(False, total)
            left = self.project(True, total).get("modifiedProducts", 0)
            if left:
                self.warnings.append(f"le passage à blanc après la projection annonce encore {left} fiches à modifier (état de la source)")
        for vertical in inputs.verticals:
            if self.rows:
                self.clock.sleep(BETWEEN_VERTICALS)
            self.batch(vertical, needed[vertical])

    # Summary

    def summary(self) -> list[str]:
        inputs = self.inputs
        lines = [f"- Verticales demandées : {', '.join(inputs.verticals)}",
                 f"- Rejeu EPREL : {'oui' if inputs.eprel_replay else 'non'}",
                 f"- SHA en marche : {self.commit or 'non lu'}",
                 f"- SHA attendu : {inputs.expected_sha or 'aucun'}"]
        if inputs.issue:
            lines.append(f"- Carte : {inputs.issue}")
        lines += [f"- Avertissement : {warning}" for warning in self.warnings]
        if inputs.source:
            lines += ["", f"### Projection {inputs.source}", "",
                      "| dryRun | Début | Fin | Inchangés | Fiches modifiées | Issues | Erreur |",
                      "| --- | --- | --- | --- | --- | --- | --- |"]
            for report in self.passes:
                error = report.get("error") or report.get("import", {}).get("abortReason") or "aucune"
                outcomes = ", ".join(f"{name} {count}" for name, count in report.get("outcomes", {}).items())
                cells = (report["dryRun"], report["startedAt"], report.get("finishedAt", ""), report.get("unchanged", 0),
                         report.get("modifiedProducts", 0), outcomes or "aucune", error)
                lines.append("| " + " | ".join(clean(cell) for cell in cells) + " |")
            lines += ["", "Le passage à blanc contrôle l'état de la source, pas ce que le batch relit : l'api attend l'écriture des "
                      "fiches avant chaque batch, qui finit sinon en FAILED." if self.passes else "Aucun rapport."]
        if self.rows:
            lines += ["", "### Verticales lancées", "", "| Verticale | État | SHA en marche | Ligne de fin |",
                      "| --- | --- | --- | --- |"]
            lines += [f"| {row.vertical} | {row.outcome} | {row.commit[:10]} | {row.line or 'aucune'} |" for row in self.rows]
            alerts = [f"| {row.vertical} | " + " | ".join(clean(alert.get(key, "")) for key in ("severity", "rule", "message"))
                      + " |" for row in self.rows for alert in row.alerts]
            lines += ["", "### Alertes ImpactScore", ""]
            lines += ["| Verticale | Sévérité | Règle | Message |", "| --- | --- | --- | --- |", *alerts] if alerts else ["Aucune."]
        launched = {row.vertical for row in self.rows}
        left = [vertical for vertical in inputs.verticals if vertical not in launched]
        if left:
            lines += ["", f"**Verticales non lancées** : {', '.join(left)}"]
        return lines


def minutes(duration: timedelta) -> str:
    return f"{-(-duration.total_seconds() // 60):.0f} min"


def interrupt(*_) -> None:
    raise KeyboardInterrupt


def main(clock: Clock | None = None) -> int:
    # GitHub cancels a step with SIGINT, then SIGTERM: both must leave a summary.
    signal.signal(signal.SIGTERM, interrupt)
    clock = clock or Clock()
    batch, verdict, reason = None, "en échec", "erreur inattendue du script"
    ssh_key = os.environ.pop("DEPLOY_SSH_KEY", "")
    try:
        inputs = Inputs.read(dict(os.environ))
        user, host = os.environ.get("DEPLOY_SSH_USER", ""), os.environ.get("DEPLOY_SSH_HOST", "")
        if not (user and host and ssh_key):
            raise Failure("secret SSH absent de l'environnement beta")
        with tempfile.TemporaryDirectory() as folder:
            target = Host(f"{user}@{host}", ssh_key, Path(folder))
            batch = BetaBatch(inputs, target, os.environ.get("GITHUB_REPOSITORY", ""), clock)
            batch.run()
        verdict, reason = "réussi", ""
    except Refusal as refusal:
        verdict, reason = "arrêté" if batch and batch.launched else "refusé", str(refusal)
    except Failure as failure:
        reason = str(failure)
    except KeyboardInterrupt:
        verdict, reason = "interrompu", "run annulé ; un batch lancé continue dans l'api"
    finally:
        lines = [f"## Batch bêta {verdict}", "", *([reason, ""] if reason else []), *(batch.summary() if batch else [])]
        text = "\n".join(lines) + "\n"
        path = os.environ.get("GITHUB_STEP_SUMMARY")
        if path:
            with open(path, "a", encoding="utf-8") as summary:
                summary.write(text)
        print(text, flush=True)
        for warning in batch.warnings if batch else []:
            print(f"::warning title=Batch bêta::{warning}")
        if reason:
            print(f"::error title=Batch bêta {verdict}::{reason}")
    return 0 if verdict == "réussi" else 1


if __name__ == "__main__":
    sys.exit(main())
