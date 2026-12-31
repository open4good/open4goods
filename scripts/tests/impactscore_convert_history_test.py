"""Tests for scripts/impactscore/convert_history_jsonl.py (GOU-5818)."""

from __future__ import annotations

import gzip
import importlib.util
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "impactscore" / "convert_history_jsonl.py"
spec = importlib.util.spec_from_file_location("convert_history_jsonl", SCRIPT)
convert = importlib.util.module_from_spec(spec)
assert spec.loader is not None
sys.modules[spec.name] = convert
spec.loader.exec_module(convert)

HEADER = "gtin,status,notRatedReason,score,position,ratedCount,coverage,methodologyVersion,methodologyRevision,scaleId,modelGroup"


def hit(gtin, vertical, status="RATED", score=6.875166443772913, position=2542, count=2855, reason=None):
    meta = {"methodologyVersion": 2, "methodologyRevision": "11f13b05", "status": status, "realWeightCoverage": 0.9058824000000001}
    if reason:
        meta["notRatedReason"] = reason
    return {
        "_id": gtin,
        "_source": {
            "vertical": vertical,
            "scores": {"ECOSCORE": {"value": score}},
            "ranking": {"globalPosition": position, "globalCount": count},
            "impactScoreMeta": meta,
        },
    }


class ConvertHistoryTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.addCleanup(self.tmp.cleanup)

    def export(self, hits, folder="2026-12-30"):
        path = self.root / folder / "notes-prod.jsonl.gz"
        path.parent.mkdir(parents=True)
        with gzip.open(path, "wt", encoding="utf-8") as out:
            for h in hits:
                out.write(json.dumps(h) + "\n\n")
        return path

    def lines(self, vertical, day="2026-12-30"):
        with gzip.open(self.root / "out" / vertical / f"{day}.csv.gz", "rt", encoding="utf-8") as handle:
            return handle.read().splitlines()

    def run_main(self, *argv):
        with redirect_stdout(io.StringIO()):
            return convert.main(list(argv))

    def test_writes_one_file_per_vertical_in_the_batch_format(self):
        path = self.export([
            hit("42420087575", "refrigerator"),
            hit("1000", "refrigerator", status="NOT_RATED", reason="LOW_COVERAGE"),
            hit("42420090933", "washing-machine", score=10.0, position=1, count=3),
        ])
        self.assertEqual(0, self.run_main("--input", str(path), "--output", str(self.root / "out")))

        self.assertEqual([
            HEADER,
            "1000,NOT_RATED,LOW_COVERAGE,,,,0.9059,2,11f13b05,,",
            "42420087575,RATED,,6.8752,2542,2855,0.9059,2,11f13b05,,",
        ], self.lines("refrigerator"))
        self.assertEqual([HEADER, "42420090933,RATED,,10,1,3,0.9059,2,11f13b05,,"], self.lines("washing-machine"))
        self.assertEqual(["refrigerator", "washing-machine"], sorted(p.name for p in (self.root / "out").iterdir()))

    def test_explicit_date_and_rerun_replace_the_day(self):
        path = self.export([hit("1", "tv")], folder="export")
        out = str(self.root / "out")
        with self.assertRaises(SystemExit):
            self.run_main("--input", str(path), "--output", out)
        self.run_main("--input", str(path), "--output", out, "--date", "2026-12-29")
        self.run_main("--input", str(path), "--output", out, "--date", "2026-12-29")
        self.assertEqual(["2026-12-29.csv.gz"], sorted(p.name for p in (self.root / "out" / "tv").iterdir()))

    def test_decimals_and_quoting_match_the_batch(self):
        self.assertEqual("0", convert.decimal(0.0))
        self.assertEqual("1.2346", convert.decimal(1.23455))
        self.assertEqual("20", convert.decimal(20.0))
        self.assertEqual('"a,""b"""', convert.csv_field('a,"b"'))
        self.assertEqual("", convert.csv_field(None))


if __name__ == "__main__":
    unittest.main()
