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

    def test_a_value_that_is_not_a_finite_number_is_refused(self):
        brand = "brand_reliability_score"
        for column in ("impact_score", "impact_score_coverage", brand):
            for value in ("nan", "inf", "-inf", "abc"):
                with self.subTest(f"{column} {value}"):
                    header, rows = self.rows("tv")
                    row = next(row for row in self.rated(rows) if row[brand])
                    row[column] = value
                    code, out, err = run(*self.write("tv", header, rows))
                    self.assertEqual((2, ""), (code, out))
                    self.assertIn(f"line 2, {column}: '{value}' is not a finite number", err)

    def test_every_published_score_not_a_number_never_passes(self):
        header, rows = self.rows("tv")
        for row in self.rated(rows):
            row["impact_score"] = "nan"
        code, out, _ = run(*self.write("tv", header, rows))
        self.assertNotEqual(0, code)
        self.assertNotIn("computed again", out)

    def test_a_scale_file_that_is_not_the_published_one_is_refused(self):
        def changed(change):
            scale = self.scale("tv")
            change(scale)
            return json.dumps(scale)

        def criterion(scale):
            return next(iter(scale["criteria"].values()))

        unusable = {
            "cut": "{",
            "a list": "[]",
            "null": "null",
            "a number": "3",
            "criteria in a list": changed(lambda scale: scale.update(criteria=list(scale["criteria"].values()))),
            "no criterion": changed(lambda scale: scale.update(criteria={})),
            "a criterion that is a text": changed(lambda scale: scale["criteria"].update(WARRANTY="x")),
            "a weight in a text": changed(lambda scale: criterion(scale).update(weight="0.05")),
            "a weight that is true": changed(lambda scale: criterion(scale).update(weight=True)),
            "a negative weight": changed(lambda scale: criterion(scale).update(weight=-0.1)),
            "a weight not a number": changed(lambda scale: criterion(scale).update(weight=float("nan"))),
            "an infinite weight": json.dumps(self.scale("tv")).replace('"weight": 0.05', '"weight": 1e999'),
            "an unknown rule": changed(lambda scale: criterion(scale).update(unknown="ZERO")),
            "no score column": changed(lambda scale: criterion(scale).pop("scoreColumn")),
            "a low value in a text": changed(lambda scale: scale["criteria"]["WARRANTY"].update(lowValue="1")),
            "no low value": changed(lambda scale: scale["criteria"]["WARRANTY"].pop("lowValue")),
            "thresholds in a list": changed(lambda scale: scale.update(thresholds=[0.5, 2])),
            "a threshold in a text": changed(lambda scale: scale["thresholds"].update(minRealCriteriaCount="2")),
            "no revision": changed(lambda scale: scale.pop("scaleRevision")),
        }
        for case, text in unusable.items():
            with self.subTest(case):
                broken = self.root / "scale.json"
                broken.write_text(text, encoding="utf-8")
                code, out, err = run(SAMPLE / "impact-tv.csv", broken)
                self.assertEqual((2, ""), (code, out), err)
                self.assertIn("scale.json", err)

    def test_a_csv_cut_or_with_a_field_too_long_is_refused(self):
        text = (SAMPLE / "impact-tv.csv").read_text(encoding="utf-8")
        lines = text.splitlines(keepends=True)
        unusable = {
            "cut in a line": text[:len(text) - len(lines[-1]) // 2],
            "cut in a quoted cell": "".join(lines[:3]) + '3999,"ACME',
            "a cell too many": "".join(lines[:2]) + lines[2].rstrip("\n") + ",1\n",
            "a field too long": "".join(lines[:2]) + lines[2].replace(",ACME,", "," + "A" * 200_000 + ",", 1),
            "a column twice": lines[0].replace("gtin,brand", "gtin,gtin", 1) + "".join(lines[1:]),
            "not a text": None,
        }
        for case, content in unusable.items():
            with self.subTest(case):
                dataset = self.root / "impact-tv.csv"
                dataset.write_bytes(content.encode("utf-8") if content is not None else b"\xff\xfe\x00gtin\n")
                code, out, err = run(dataset, SAMPLE / "impact-tv-scale.json")
                self.assertEqual((2, ""), (code, out), err)
                self.assertIn("impact-tv.csv", err)

    def test_a_damaged_encrypted_or_oversized_zip_is_refused(self):
        archive = self.root / "impact-tv.zip"
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as out:
            out.write(SAMPLE / "impact-tv.csv", "impact-tv.csv")
        whole = archive.read_bytes()
        damaged = bytearray(whole)
        damaged[60:90] = bytes(30)
        encrypted = bytearray(whole)
        for signature, flags in ((b"PK\x03\x04", 6), (b"PK\x01\x02", 8)):
            encrypted[whole.index(signature) + flags] |= 1
        for case, content in {"cut": whole[:len(whole) // 2], "damaged": bytes(damaged),
                              "encrypted": bytes(encrypted)}.items():
            with self.subTest(case):
                archive.write_bytes(content)
                code, out, err = run(archive, SAMPLE / "impact-tv-scale.json")
                self.assertEqual((2, ""), (code, out), err)
                self.assertIn("impact-tv.zip", err)
        archive.write_bytes(whole)
        limit = recompute.MAX_BYTES
        self.addCleanup(setattr, recompute, "MAX_BYTES", limit)
        # Between the size of the scale file and the size of the CSV
        recompute.MAX_BYTES = (SAMPLE / "impact-tv.csv").stat().st_size - 1
        self.assertLess((SAMPLE / "impact-tv-scale.json").stat().st_size, recompute.MAX_BYTES)
        for dataset in (archive, SAMPLE / "impact-tv.csv"):
            with self.subTest(dataset.name):
                code, out, err = run(dataset, SAMPLE / "impact-tv-scale.json")
                self.assertEqual((2, ""), (code, out), err)
                self.assertIn(f"impact-tv.csv{' of impact-tv.zip' if dataset == archive else ''} is larger than the"
                              f" {recompute.MAX_BYTES} bytes this script reads", err)

    def test_a_missing_file_is_refused(self):
        code, out, err = run(self.root / "absent.zip", SAMPLE / "impact-tv-scale.json")
        self.assertEqual((2, ""), (code, out))
        self.assertIn("absent.zip", err)

    def test_a_row_that_contradicts_itself_fails(self):
        def rated_without_score(rows):
            self.rated(rows)[0]["impact_score"] = ""
            return "status RATED without impact_score"

        def score_without_status(rows):
            self.rated(rows)[0]["impact_score_status"] = "NOT_RATED"
            return "impact_score with the status NOT_RATED"

        def twice(rows):
            rows.append(dict(rows[0]))
            return "gtin 3000 is on 2 lines"

        def unknown_criterion(rows):
            self.rated(rows)[0]["impact_score_not_applicable"] = "SOMETHING_ELSE"
            return "impact_score_not_applicable names SOMETHING_ELSE, which the scale file does not have"

        for change in (rated_without_score, score_without_status, twice, unknown_criterion):
            with self.subTest(change.__name__):
                header, rows = self.rows("tv")
                message = change(rows)
                code, out, _ = run(*self.write("tv", header, rows))
                self.assertEqual(1, code, out)
                self.assertIn(message, out)

    def test_a_note_for_a_criterion_that_does_not_apply_fails(self):
        header, rows = self.rows("air-conditioner")
        row = next(row for row in self.rated(rows) if row["impact_score_not_applicable"])
        key = not_applicable(row)[0]
        row[self.scale("air-conditioner")["criteria"][key]["scoreColumn"]] = "2.5"
        code, out, _ = run(*self.write("air-conditioner", header, rows))
        self.assertEqual(1, code, out)
        self.assertIn(f"{row['gtin']}: a note for {key}, which impact_score_not_applicable lists", out)

    def test_what_is_not_checked_is_said(self):
        header, rows = self.rows("tv")
        code, out, _ = run(*self.write("tv", header, rows))
        self.assertEqual(0, code)
        self.assertIn("Not checked: 2 rows without score.", out)
        for absent, sentence in (("minRealWeightCoverage", "the minimum coverage, absent from the scale file"),
                                 ("minRealCriteriaCount", "the minimum number of known criteria, absent from the scale"
                                                          " file")):
            with self.subTest(absent):
                scale = self.scale("tv")
                del scale["thresholds"][absent]
                code, out, _ = run(*self.write("tv", header, rows, scale))
                self.assertEqual(0, code)
                self.assertIn(sentence, out)
        scale = self.scale("tv")
        del scale["thresholds"]
        code, out, _ = run(*self.write("tv", header, rows, scale))
        self.assertEqual(0, code)
        self.assertIn("Not checked: 2 rows without score; the minimum coverage, absent from the scale file; the minimum"
                      " number of known criteria, absent from the scale file.", out)


if __name__ == "__main__":
    unittest.main()
