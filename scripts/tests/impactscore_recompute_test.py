"""Tests for scripts/opendata/impactscore_recompute.py (GOU-5828).

The files of fixtures/impactscore-recompute are what the real batch scores and the real open data pass publishes for
two categories started in version 3: the Java test ImpactScoreOpenDataSampleTest fails when they differ. No test here
writes the formula again; each negative test changes one published value and expects the script to fail.
"""

from __future__ import annotations

import csv
import importlib.util
import io
import json
import sys
import tempfile
import unittest
import zipfile
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "opendata" / "impactscore_recompute.py"
spec = importlib.util.spec_from_file_location("impactscore_recompute", SCRIPT)
recompute = importlib.util.module_from_spec(spec)
assert spec.loader is not None
sys.modules[spec.name] = recompute
spec.loader.exec_module(recompute)

SAMPLE = Path(__file__).resolve().parent / "fixtures" / "impactscore-recompute"
CATEGORIES = ("air-conditioner", "tv")


def not_applicable(row):
    return [key.strip() for key in row["impact_score_not_applicable"].split("|") if key.strip()]


def run(dataset, scale):
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = recompute.main([str(dataset), str(scale)])
    return code, out.getvalue(), err.getvalue()


class RecomputeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.addCleanup(self.tmp.cleanup)

    def rows(self, category):
        with open(SAMPLE / f"impact-{category}.csv", newline="", encoding="utf-8") as handle:
            reader = csv.DictReader(handle)
            return list(reader.fieldnames), list(reader)

    def scale(self, category):
        return json.loads((SAMPLE / f"impact-{category}-scale.json").read_text(encoding="utf-8"))

    def write(self, category, header, rows, scale=None):
        """A changed copy of the sample: its CSV and its scale file."""
        dataset = self.root / f"impact-{category}.csv"
        with open(dataset, "w", newline="", encoding="utf-8") as handle:
            writer = csv.DictWriter(handle, fieldnames=header, lineterminator="\n")
            writer.writeheader()
            writer.writerows(rows)
        scale_file = self.root / f"impact-{category}-scale.json"
        scale_file.write_text(json.dumps(scale or self.scale(category)), encoding="utf-8")
        return dataset, scale_file

    def rated(self, rows):
        return [row for row in rows if row["impact_score"]]

    def test_every_score_of_the_engine_is_found_again(self):
        for category in CATEGORIES:
            with self.subTest(category):
                _, rows = self.rows(category)
                code, out, err = run(SAMPLE / f"impact-{category}.csv", SAMPLE / f"impact-{category}-scale.json")
                self.assertEqual((0, ""), (code, err), out)
                self.assertIn(f"{len(self.rated(rows))} scores computed again, all within 0.0001", out)
                self.assertIn(f"{len(rows) - len(self.rated(rows))} rows without score", out)

    def test_the_sample_holds_every_case_of_the_formula(self):
        cases = set()
        for category in CATEGORIES:
            _, rows = self.rows(category)
            scale = self.scale(category)
            self.assertGreater(len(self.rated(rows)), 3)
            self.assertTrue(any(not row["impact_score"] for row in rows))
            for row in self.rated(rows):
                skipped = not_applicable(row)
                cases.update("not applicable" for key in skipped if key in scale["criteria"])
                for key, criterion in scale["criteria"].items():
                    known = "known" if row[criterion["scoreColumn"]] else "unknown"
                    if key not in skipped:
                        cases.add(f"{criterion['unknown']} {known}")
        self.assertEqual({"LOW_VALUE known", "LOW_VALUE unknown", "OUT_OF_TOTAL known", "OUT_OF_TOTAL unknown",
                          "not applicable"}, cases)

    def test_the_published_zip_is_read_as_its_csv(self):
        archive = self.root / "impact-tv.zip"
        with zipfile.ZipFile(archive, "w") as out:
            out.write(SAMPLE / "impact-tv.csv", "impact-tv.csv")
        code, out, _ = run(archive, SAMPLE / "impact-tv-scale.json")
        self.assertEqual(0, code)
        self.assertIn("impact-tv.zip", out)

    def test_a_wrong_score_fails(self):
        header, rows = self.rows("tv")
        row = self.rated(rows)[0]
        row["impact_score"] = str(float(row["impact_score"]) + 0.001)
        code, out, _ = run(*self.write("tv", header, rows))
        self.assertEqual(1, code)
        self.assertIn(f"{row['gtin']}: impact_score published", out)
        self.assertIn("1 differences", out)

    def test_a_wrong_criterion_note_fails(self):
        for category in CATEGORIES:
            scale = self.scale(category)
            for key, criterion in scale["criteria"].items():
                with self.subTest(f"{category} {key}"):
                    header, rows = self.rows(category)
                    row = next(row for row in self.rated(rows) if row[criterion["scoreColumn"]])
                    note = float(row[criterion["scoreColumn"]])
                    row[criterion["scoreColumn"]] = str(note - 0.5 if note >= 0.5 else note + 0.5)
                    code, out, _ = run(*self.write(category, header, rows))
                    self.assertEqual(1, code, out)
                    self.assertIn(f"{row['gtin']}: impact_score published", out)

    def test_a_wrong_weight_of_the_scale_fails(self):
        for category in CATEGORIES:
            for key, criterion in self.scale(category)["criteria"].items():
                with self.subTest(f"{category} {key}"):
                    header, rows = self.rows(category)
                    scale = self.scale(category)
                    scale["criteria"][key]["weight"] = criterion["weight"] * 1.5 + 0.1
                    code, out, _ = run(*self.write(category, header, rows, scale))
                    self.assertEqual(1, code, out)

    def test_a_wrong_low_value_fails_when_a_rated_product_counts_at_it(self):
        for category in CATEGORIES:
            header, rows = self.rows(category)
            used = set()
            for key, criterion in self.scale(category)["criteria"].items():
                if "lowValue" not in criterion:
                    continue
                at_low_value = any(not row[criterion["scoreColumn"]] and key not in not_applicable(row)
                                   for row in self.rated(rows))
                used.update([key] if at_low_value else [])
                with self.subTest(f"{category} {key}"):
                    scale = self.scale(category)
                    scale["criteria"][key]["lowValue"] = criterion["lowValue"] + 0.5
                    code, out, _ = run(*self.write(category, header, rows, scale))
                    self.assertEqual(1 if at_low_value else 0, code, out)
            self.assertTrue(used, f"no rated product of {category} counts a criterion at its low value")

    def test_a_wrong_coverage_fails(self):
        header, rows = self.rows("air-conditioner")
        row = self.rated(rows)[0]
        row["impact_score_coverage"] = "0.1234"
        code, out, _ = run(*self.write("air-conditioner", header, rows))
        self.assertEqual(1, code)
        self.assertIn(f"{row['gtin']}: impact_score_coverage published 0.1234", out)

    def test_a_rated_row_below_a_threshold_fails(self):
        header, rows = self.rows("tv")
        scale = self.scale("tv")
        scale["thresholds"] = {"minRealWeightCoverage": 1.01, "minRealCriteriaCount": 99}
        code, out, _ = run(*self.write("tv", header, rows, scale))
        self.assertEqual(1, code)
        self.assertIn("below the threshold 1.01", out)
        self.assertIn("the minimum is 99", out)

    def test_a_criterion_that_does_not_apply_is_left_out(self):
        header, rows = self.rows("air-conditioner")
        row = next(row for row in self.rated(rows) if row["impact_score_not_applicable"])
        row["impact_score_not_applicable"] = ""
        code, out, _ = run(*self.write("air-conditioner", header, rows))
        self.assertEqual(1, code)
        self.assertIn(f"{row['gtin']}: impact_score published", out)

    def test_files_of_two_publications_are_refused_with_their_revisions(self):
        for field in ("scaleRevision", "methodologyRevision"):
            with self.subTest(field):
                header, rows = self.rows("tv")
                scale = self.scale("tv")
                published = scale[field]
                scale[field] = "0a0a0a0a"
                code, out, err = run(*self.write("tv", header, rows, scale))
                self.assertEqual((2, ""), (code, out))
                self.assertIn("not of the same publication", err)
                self.assertIn(published, err)
                self.assertIn("0a0a0a0a", err)

    def test_a_file_without_the_columns_of_the_score_is_refused(self):
        header, rows = self.rows("tv")
        column = next(iter(self.scale("tv")["criteria"].values()))["scoreColumn"]
        header = [name for name in header if name != column]
        rows = [{name: row[name] for name in header} for row in rows]
        code, _, err = run(*self.write("tv", header, rows))
        self.assertEqual(2, code)
        self.assertIn(f"has no column {column}", err)

    def test_a_file_without_any_score_is_refused(self):
        header, rows = self.rows("tv")
        for row in rows:
            row["impact_score"] = ""
        code, _, err = run(*self.write("tv", header, rows))
        self.assertEqual(2, code)
        self.assertIn("holds no ImpactScore", err)

    def test_an_unreadable_scale_file_is_refused(self):
        broken = self.root / "scale.json"
        broken.write_text("{", encoding="utf-8")
        code, _, err = run(SAMPLE / "impact-tv.csv", broken)
        self.assertEqual(2, code)
        self.assertIn("Unreadable file", err)


if __name__ == "__main__":
    unittest.main()
