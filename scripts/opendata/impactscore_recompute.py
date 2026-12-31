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

Exit code: 0 when every score is found again; 1 when a score, a coverage or a threshold differs;
2 when nothing could be compared (files of two publications, no score, unreadable file).

Standard library only. Usage:
  python3 scripts/opendata/impactscore_recompute.py impact-tv.zip impact-tv-scale.json
"""

import argparse
import csv
import io
import json
import sys
import zipfile
from pathlib import Path

TOLERANCE = 0.0001
# The engine compares a coverage to its threshold within this margin
THRESHOLD_MARGIN = 1e-9
SCORE = "impact_score"
COVERAGE = "impact_score_coverage"
NOT_APPLICABLE = "impact_score_not_applicable"
METHODOLOGY_REVISION = "methodology_revision"
SCALE_REVISION = "scale_revision"
SEPARATOR = "|"
OUT_OF_TOTAL = "OUT_OF_TOTAL"
SHOWN_DIFFERENCES = 20


class Unusable(Exception):
    """The two files cannot be compared."""


def read_rows(path):
    """Header and rows of the CSV, read from the file itself or from the zip that holds it."""
    path = Path(path)
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as archive:
            names = [name for name in archive.namelist() if name.endswith(".csv")]
            if len(names) != 1:
                raise Unusable(f"{path.name}: one CSV expected in the zip, found {names or 'none'}")
            text = archive.read(names[0]).decode("utf-8-sig")
    else:
        text = path.read_text(encoding="utf-8-sig")
    reader = csv.DictReader(io.StringIO(text, newline=""))
    return reader.fieldnames or [], list(reader)


def recompute(row, scale):
    """Score, coverage and number of criteria with a note of a row, from the scale file."""
    not_applicable = {key.strip() for key in row[NOT_APPLICABLE].split(SEPARATOR) if key.strip()}
    weighted = counted = known = applicable = 0.0
    known_count = 0
    for key, criterion in scale["criteria"].items():
        if key in not_applicable:
            continue
        weight = criterion["weight"]
        out_of_total = criterion.get("unknown") == OUT_OF_TOTAL
        cell = row[criterion["scoreColumn"]].strip()
        if cell:
            note = float(cell)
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
    return score, coverage, known_count


def check(dataset, scale_path, out=None):
    """Compares every score of the dataset to the one the scale file gives. Returns the number of differences."""
    scale = json.loads(Path(scale_path).read_text(encoding="utf-8"))
    header, rows = read_rows(dataset)
    name = Path(dataset).name
    columns = [SCORE, COVERAGE, NOT_APPLICABLE, METHODOLOGY_REVISION, SCALE_REVISION]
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
    for row in scored:
        score, coverage, known_count = recompute(row, scale)
        gtin = row.get("gtin", "?")
        if score is None or abs(score - float(row[SCORE])) > TOLERANCE:
            differences.append(f"{gtin}: {SCORE} published {row[SCORE]}, computed {score}")
        if coverage is None or abs(coverage - float(row[COVERAGE])) > TOLERANCE:
            differences.append(f"{gtin}: {COVERAGE} published {row[COVERAGE]}, computed {coverage}")
        elif min_coverage is not None and coverage < min_coverage - THRESHOLD_MARGIN:
            differences.append(f"{gtin}: rated with a coverage of {coverage}, below the threshold {min_coverage}")
        if min_count is not None and known_count < min_count:
            differences.append(f"{gtin}: rated with {known_count} known criteria, the minimum is {min_count}")

    for difference in differences[:SHOWN_DIFFERENCES]:
        print(difference, file=out)
    if len(differences) > SHOWN_DIFFERENCES:
        print(f"... and {len(differences) - SHOWN_DIFFERENCES} more", file=out)
    without = len(rows) - len(scored)
    if differences:
        print(f"{name}: {len(differences)} differences on {len(scored)} scores (tolerance {TOLERANCE}).", file=out)
    else:
        print(f"{name}: {len(scored)} scores computed again, all within {TOLERANCE} of the published ones;"
              f" {without} rows without score.", file=out)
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
        return 2
    except (OSError, ValueError, KeyError, zipfile.BadZipFile) as error:
        print(f"Unreadable file: {type(error).__name__}: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
