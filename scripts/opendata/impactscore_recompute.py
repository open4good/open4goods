#!/usr/bin/env python3
"""Compute again the ImpactScore of every product of a Nudger open data file (GOU-5828).

Two published files are enough, and both come from the same publication:
  - the dataset of a category, impact-<category>.zip (or the CSV it holds);
  - its scale file, impact-<category>-scale.json, named by the manifest of the dataset
    (impactScore.scaleFile in impact-<category>-manifest.json).

For each row that holds an impact_score:

    impact_score = 4 x sum(weight x note) / sum(weight)

over the criteria of the scale file. The note of a criterion, from 0 to 5, is its <criterion>_score
column. When that column is empty, the criterion is left out if impact_score_not_applicable lists it
or if the scale file says "unknown": "OUT_OF_TOTAL"; otherwise it counts at its lowValue.
impact_score_coverage is the weight of the criteria with a note over the weight of the criteria that
apply, the OUT_OF_TOTAL ones apart. A row with a score must reach the thresholds of the scale file.

Tolerance: 0.0001. The file rounds a criterion note to 6 decimals and a score to 4. The weights and
the low values of the scale file are not rounded. A weighted mean of notes each off by at most
0.0000005 is off by as much, so 4 times the mean is off by at most 0.000002; the published score is
off by at most 0.00005. The two differ by less than 0.000052: any larger gap is a real difference.
The coverage, computed from the unrounded weights and published with 4 decimals, is within 0.00005.

Exit code:
  0  every score is found again;
  1  a score, a coverage or a threshold differs, or a row contradicts itself: a status RATED without
     score or a score with another status, a GTIN on two lines, a criterion that does not apply but
     has a note, or that the scale file does not have;
  2  nothing was compared: files of two publications, no score, a file that cannot be read, a value
     that is not a finite number. The reason is on the error output.

What is not checked is said in the result: the rows without score, which have no criterion note, and
a threshold the scale file does not give.

Standard library only. Usage:
  python3 scripts/opendata/impactscore_recompute.py impact-tv.zip impact-tv-scale.json
"""

import argparse
import csv
import io
import json
import math
import sys
import zipfile
import zlib
from pathlib import Path

TOLERANCE = 0.0001
# The engine compares a coverage to its threshold within this margin
THRESHOLD_MARGIN = 1e-9
# Largest file read, zip entry included: fifty times the largest dataset published when this was written
MAX_BYTES = 256 * 1024 * 1024
SCORE = "impact_score"
COVERAGE = "impact_score_coverage"
STATUS = "impact_score_status"
RATED = "RATED"
NOT_APPLICABLE = "impact_score_not_applicable"
METHODOLOGY_REVISION = "methodology_revision"
SCALE_REVISION = "scale_revision"
GTIN = "gtin"
SEPARATOR = "|"
LOW_VALUE = "LOW_VALUE"
OUT_OF_TOTAL = "OUT_OF_TOTAL"
SHOWN_DIFFERENCES = 20
# Key of the line number of a row, which no column of the file can be named
LINE = object()


class Unusable(Exception):
    """The two files cannot be compared."""


def check_size(name, size):
    if size > MAX_BYTES:
        raise Unusable(f"{name} is larger than the {MAX_BYTES} bytes this script reads ({size} bytes): this is not a"
                       " published file of one category.")


def is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value)


def read_scale(path):
    """The scale file, refused unless it has every field the computation reads, with the type it reads."""
    path = Path(path)
    name = path.name
    check_size(name, path.stat().st_size)
    try:
        scale = json.loads(path.read_text(encoding="utf-8-sig"))
    except ValueError as error:
        raise Unusable(f"{name} is not a JSON file: {error}") from error

    def refuse(what):
        raise Unusable(f"{name} is not a scale file of the ImpactScore: {what}.")

    if not isinstance(scale, dict):
        refuse("a JSON object is expected")
    for field in ("methodologyRevision", "scaleRevision"):
        if not isinstance(scale.get(field), str) or not scale[field]:
            refuse(f"{field} is absent")
    criteria = scale.get("criteria")
    if not isinstance(criteria, dict) or not criteria:
        refuse("criteria must be an object with a criterion at least")
    for key, criterion in criteria.items():
        if not isinstance(criterion, dict):
            refuse(f"the criterion {key} must be an object")
        if not is_number(criterion.get("weight")) or criterion["weight"] < 0:
            refuse(f"the weight of {key} must be a number, zero or more")
        if not isinstance(criterion.get("scoreColumn"), str) or not criterion["scoreColumn"]:
            refuse(f"{key} has no scoreColumn")
        if criterion.get("unknown") not in (LOW_VALUE, OUT_OF_TOTAL):
            refuse(f"the unknown rule of {key} must be {LOW_VALUE} or {OUT_OF_TOTAL}")
        if criterion["unknown"] == LOW_VALUE and not is_number(criterion.get("lowValue")):
            refuse(f"the lowValue of {key} must be a number")
    thresholds = scale.get("thresholds")
    if thresholds is not None and not isinstance(thresholds, dict):
        refuse("thresholds must be an object")
    for field in ("minRealWeightCoverage", "minRealCriteriaCount"):
        if (thresholds or {}).get(field) is not None and not is_number(thresholds[field]):
            refuse(f"thresholds.{field} must be a number")
    return scale


def read_rows(path):
    """Header and rows of the CSV, read from the file itself or from the zip that holds it."""
    path = Path(path)
    name = path.name
    try:
        if zipfile.is_zipfile(path):
            with zipfile.ZipFile(path) as archive:
                entries = [entry for entry in archive.infolist() if entry.filename.endswith(".csv")]
                if len(entries) != 1:
                    found = [entry.filename for entry in entries] or "none"
                    raise Unusable(f"{name}: one CSV expected in the zip, found {found}")
                check_size(f"{entries[0].filename} of {name}", entries[0].file_size)
                content = archive.read(entries[0])
        else:
            check_size(name, path.stat().st_size)
            content = path.read_bytes()
        text = content.decode("utf-8-sig")
    except (zipfile.BadZipFile, zlib.error, RuntimeError, EOFError, UnicodeDecodeError) as error:
        # RuntimeError: an encrypted entry, or a compression this Python does not read
        raise Unusable(f"{name} is not a readable zip or CSV file: {error}") from error

    reader = csv.DictReader(io.StringIO(text, newline=""), strict=True)
    try:
        header = list(reader.fieldnames or [])
        if len(set(header)) != len(header):
            raise Unusable(f"{name}: a column is named twice in the header.")
        rows = []
        for row in reader:
            if None in row or None in row.values():
                raise Unusable(f"{name}, line {reader.line_num}: not as many cells as the header has columns;"
                               " the file is cut or damaged.")
            row[LINE] = reader.line_num
            rows.append(row)
    except csv.Error as error:
        raise Unusable(f"{name}, line {reader.line_num}: not a CSV line: {error}") from error
    return header, rows


def number(row, column):
    """The finite number of a cell: 'nan' and 'inf' would pass any comparison."""
    cell = row[column].strip()
    try:
        value = float(cell)
    except ValueError:
        value = math.nan
    if not math.isfinite(value):
        raise Unusable(f"line {row[LINE]}, {column}: '{cell}' is not a finite number.")
    return value


def recompute(row, scale):
    """Score, coverage and number of criteria with a note of a row, from the scale file, and what the row contradicts."""
    not_applicable = {key.strip() for key in row[NOT_APPLICABLE].split(SEPARATOR) if key.strip()}
    faults = [f"{NOT_APPLICABLE} names {key}, which the scale file does not have"
              for key in sorted(not_applicable - scale["criteria"].keys())]
    weighted = counted = known = applicable = 0.0
    known_count = 0
    for key, criterion in scale["criteria"].items():
        has_note = bool(row[criterion["scoreColumn"]].strip())
        if key in not_applicable:
            if has_note:
                faults.append(f"a note for {key}, which {NOT_APPLICABLE} lists")
            continue
        weight = criterion["weight"]
        out_of_total = criterion["unknown"] == OUT_OF_TOTAL
        if has_note:
            note = number(row, criterion["scoreColumn"])
            if not out_of_total:
                known += weight
                known_count += 1
        elif out_of_total:
            continue
        else:
            note = criterion["lowValue"]
        if not out_of_total:
            applicable += weight
        weighted += weight * note
        counted += weight
    score = 4 * weighted / counted if counted > 0 else None
    coverage = known / applicable if applicable > 0 else None
    return score, coverage, known_count, faults


def differs(computed, published):
    """True unless the two are within the tolerance; written so that a value that is not a number differs."""
    return computed is None or not abs(computed - published) <= TOLERANCE


def check(dataset, scale_path, out=None):
    """Compares every score of the dataset to the one the scale file gives. Returns the number of differences."""
    scale = read_scale(scale_path)
    header, rows = read_rows(dataset)
    name = Path(dataset).name
    columns = [GTIN, SCORE, COVERAGE, STATUS, NOT_APPLICABLE, METHODOLOGY_REVISION, SCALE_REVISION]
    columns += [criterion["scoreColumn"] for criterion in scale["criteria"].values()]
    missing = [column for column in columns if column not in header]
    if missing:
        raise Unusable(f"{name} has no column {', '.join(missing)}: this file and {Path(scale_path).name} are not"
                       " of the same publication, or the category is not in version 3 of the method.")
    scored = [row for row in rows if row[SCORE].strip()]
    if not scored:
        raise Unusable(f"{name} holds no ImpactScore: nothing to compute again.")
    expected = (scale["methodologyRevision"], scale["scaleRevision"])
    others = {(row[METHODOLOGY_REVISION], row[SCALE_REVISION]) for row in scored} - {expected}
    if others:
        found = ", ".join(f"methodology {methodology} and scale {revision}" for methodology, revision in sorted(others))
        raise Unusable(f"{name} holds scores of revisions {found}; {Path(scale_path).name} is of methodology"
                       f" {expected[0]} and scale {expected[1]}. The two files are not of the same publication:"
                       " download both again, the manifest of the dataset names its scale file.")

    thresholds = scale.get("thresholds") or {}
    min_coverage = thresholds.get("minRealWeightCoverage")
    min_count = thresholds.get("minRealCriteriaCount")
    differences = []
    lines = {}
    for row in rows:
        lines.setdefault(row[GTIN], []).append(row[LINE])
        if not row[SCORE].strip() and row[STATUS].strip() == RATED:
            differences.append(f"{row[GTIN]}: status {RATED} without {SCORE}")
    differences += [f"gtin {gtin} is on {len(found)} lines: {', '.join(map(str, found))}"
                    for gtin, found in lines.items() if len(found) > 1]
    for row in scored:
        gtin = row[GTIN]
        published_score, published_coverage = number(row, SCORE), number(row, COVERAGE)
        score, coverage, known_count, faults = recompute(row, scale)
        differences += [f"{gtin}: {fault}" for fault in faults]
        if row[STATUS].strip() != RATED:
            differences.append(f"{gtin}: {SCORE} with the status {row[STATUS].strip() or 'empty'}")
        if differs(score, published_score):
            differences.append(f"{gtin}: {SCORE} published {row[SCORE]}, computed {score}")
        if differs(coverage, published_coverage):
            differences.append(f"{gtin}: {COVERAGE} published {row[COVERAGE]}, computed {coverage}")
        elif min_coverage is not None and coverage < min_coverage - THRESHOLD_MARGIN:
            differences.append(f"{gtin}: rated with a coverage of {coverage}, below the threshold {min_coverage}")
        if min_count is not None and known_count < min_count:
            differences.append(f"{gtin}: rated with {known_count} known criteria, the minimum is {min_count}")

    for difference in differences[:SHOWN_DIFFERENCES]:
        print(difference, file=out)
    if len(differences) > SHOWN_DIFFERENCES:
        print(f"... and {len(differences) - SHOWN_DIFFERENCES} more", file=out)
    unchecked = [f"{len(rows) - len(scored)} rows without score"]
    if min_coverage is None:
        unchecked.append("the minimum coverage, absent from the scale file")
    if min_count is None:
        unchecked.append("the minimum number of known criteria, absent from the scale file")
    if differences:
        print(f"{name}: {len(differences)} differences on {len(scored)} scores (tolerance {TOLERANCE}).", file=out)
    else:
        print(f"{name}: {len(scored)} scores computed again, all within {TOLERANCE} of the published ones.", file=out)
    print(f"Not checked: {'; '.join(unchecked)}.", file=out)
    return len(differences)


def main(argv=None):
    parser = argparse.ArgumentParser(description="Compute again the ImpactScore of a Nudger open data file.")
    parser.add_argument("dataset", help="impact-<category>.zip, or the CSV it holds")
    parser.add_argument("scale", help="impact-<category>-scale.json of the same publication")
    args = parser.parse_args(argv)
    try:
        return 1 if check(args.dataset, args.scale) else 0
    except Unusable as error:
        print(error, file=sys.stderr)
    except OSError as error:
        print(f"Unreadable file: {error}", file=sys.stderr)
    except Exception as error:
        # A public script never ends on a Python trace: whatever the file holds, the answer is "not compared"
        print(f"Nothing compared, unexpected content in {args.dataset} or {args.scale}:"
              f" {type(error).__name__}: {error}", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
