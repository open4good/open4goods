#!/usr/bin/env python3
"""Convert a JSONL export of ImpactScore notes to the daily history files (GOU-5818).

The batch writes one file per run and per vertical, <folder>/<vertical>/<YYYY-MM-DD>.csv.gz
(docs/impactscore/snapshots.md). This script writes the same format from an export of Elasticsearch
hits, one JSON object per line (_id, _source.vertical, _source.scores.ECOSCORE.value,
_source.ranking.globalPosition/globalCount, _source.impactScoreMeta), such as
~paperclip/data/impactscore-history/2026-12-30/notes-prod.jsonl.gz.

The export has neither the scale nor the models: scaleId and modelGroup stay empty. Do not convert
a day when the vertical is scored by model: its ranks count models, and the file could not say so.
The date is --date, or the name of the folder of the input when it is a YYYY-MM-DD date.

Standard library only. Usage:
  python3 scripts/impactscore/convert_history_jsonl.py --input <notes.jsonl.gz> --output <folder> [--date YYYY-MM-DD]
"""

import argparse
import gzip
import json
import os
import re
import sys
import tempfile
from collections import defaultdict
from datetime import date
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

COLUMNS = [
    "gtin",
    "status",
    "notRatedReason",
    "score",
    "position",
    "ratedCount",
    "coverage",
    "methodologyVersion",
    "methodologyRevision",
    "scaleId",
    "modelGroup",
]
DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


def decimal(value):
    """Four decimals, half up, without trailing zeros: the format of the batch."""
    if value is None:
        return None
    rounded = Decimal(repr(float(value))).quantize(Decimal("0.0001"), rounding=ROUND_HALF_UP).normalize()
    return format(rounded, "f")


def csv_field(value):
    """Quoted only when the value holds a comma, a quote or a line break, as the batch."""
    if value is None:
        return ""
    text = str(value)
    if any(c in text for c in ',"\n\r'):
        return '"' + text.replace('"', '""') + '"'
    return text


def row(hit):
    source = hit.get("_source") or {}
    meta = source.get("impactScoreMeta") or {}
    status = meta.get("status")
    rated = status == "RATED"
    score = ((source.get("scores") or {}).get("ECOSCORE") or {}).get("value")
    ranking = source.get("ranking") or {}
    ranked = rated and (ranking.get("globalCount") or 0) > 0
    version = meta.get("methodologyVersion")
    return [
        str(hit["_id"]),
        status,
        meta.get("notRatedReason"),
        decimal(score) if rated else None,
        str(ranking.get("globalPosition")) if ranked and ranking.get("globalPosition") is not None else None,
        str(ranking.get("globalCount")) if ranked else None,
        decimal(meta.get("realWeightCoverage")),
        None if version is None else str(version),
        meta.get("methodologyRevision"),
        None,
        None,
    ]


def read_rows(path):
    """Rows per vertical; a line without vertical or id is skipped and counted."""
    rows = defaultdict(list)
    skipped = 0
    opener = gzip.open if str(path).endswith(".gz") else open
    with opener(path, "rt", encoding="utf-8") as handle:
        for line in handle:
            if not line.strip():
                continue
            hit = json.loads(line)
            vertical = (hit.get("_source") or {}).get("vertical")
            if not vertical or hit.get("_id") is None:
                skipped += 1
                continue
            rows[vertical].append(row(hit))
    return rows, skipped


def write_atomically(target, rows):
    target.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix="." + target.name, suffix=".tmp", dir=target.parent)
    try:
        with os.fdopen(fd, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", mtime=0) as out:
            lines = [",".join(COLUMNS)]
            lines += [",".join(csv_field(v) for v in r) for r in sorted(rows, key=lambda r: r[0])]
            out.write(("\n".join(lines) + "\n").encode("utf-8"))
        os.replace(tmp, target)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def resolve_date(input_path, explicit):
    day = explicit or Path(input_path).resolve().parent.name
    if not DATE.match(day):
        raise SystemExit(f"No date: pass --date YYYY-MM-DD (folder name {day!r} is not a date)")
    date.fromisoformat(day)
    return day


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--input", required=True, help="JSONL export, gzipped or not")
    parser.add_argument("--output", required=True, help="history folder, one sub-folder per vertical")
    parser.add_argument("--date", help="day of the notes, YYYY-MM-DD (default: folder name of the input)")
    args = parser.parse_args(argv)

    day = resolve_date(args.input, args.date)
    rows, skipped = read_rows(args.input)
    for vertical in sorted(rows):
        target = Path(args.output) / vertical / f"{day}.csv.gz"
        write_atomically(target, rows[vertical])
        print(f"{target}: {len(rows[vertical])} lines, {target.stat().st_size} bytes")
    if skipped:
        print(f"{skipped} lines without vertical or id skipped", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
