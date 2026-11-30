#!/usr/bin/env python3
"""Summary of an Extended EPREL collect (POC GOU-3274): aggregates the artefacts written by collect.py into CSV.

Writes to --csv-dir:
- coverage.csv: per category and parameter, products with at least one kept value, proposed, kept and rejected
  values, products with conflicting kept values;
- products.csv: per product, real criteria (G and D parameters with a kept value), kept and rejected values, cost,
  duration, turns and tokens of its last successful run;
- rejections.csv: per category and motif, rejected values;
- costs.csv: per category and run status, runs, total and mean cost, mean and maximum duration, mean turns and
  tokens (from runs.csv, every attempt counted).

Standard library only. Usage:
  python3 scripts/extended-eprel/summarize.py --artefacts ~/extended-eprel-artefacts --csv-dir ~/extended-eprel-summary
"""

from __future__ import annotations

import argparse
import csv
import json
from collections import defaultdict
from pathlib import Path


def number(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def mean(values: list[float]) -> str:
    return f"{sum(values) / len(values):.4f}" if values else ""


def load_controlled(artefacts: Path) -> list[dict]:
    return [json.loads(path.read_text(encoding="utf-8")) for path in sorted(artefacts.glob("*/*/controlled.json"))]


def load_runs(artefacts: Path) -> list[dict]:
    path = artefacts / "runs.csv"
    if not path.exists():
        return []
    with path.open(encoding="utf-8", newline="") as handle:
        return list(csv.DictReader(handle))


def coverage_rows(records: list[dict]) -> list[dict]:
    stats: dict[tuple[str, str], dict] = {}
    products = defaultdict(int)
    for record in records:
        products[record["category"]] += 1
        for key, entry in record["parameters"].items():
            row = stats.setdefault((record["category"], key), {
                "category": record["category"], "parameter": key, "level": entry["level"], "covered": 0,
                "proposed": 0, "kept": 0, "rejected": 0, "conflicts": 0})
            row["covered"] += 1 if entry["kept"] else 0
            row["proposed"] += len(entry["values"])
            row["kept"] += entry["kept"]
            row["rejected"] += len(entry["values"]) - entry["kept"]
            row["conflicts"] += 1 if entry["conflict"] else 0
    for row in stats.values():
        row["products"] = products[row["category"]]
        row["coverage"] = f"{row['covered'] / row['products']:.3f}"
    return [stats[key] for key in sorted(stats)]


def product_rows(records: list[dict]) -> list[dict]:
    rows = []
    for record in records:
        entries = record["parameters"].values()
        values = [v for entry in entries for v in entry["values"]]
        kept = sum(1 for v in values if v["status"] == "kept")
        run = record.get("run", {})
        rows.append({
            "category": record["category"], "gtin": record["gtin"],
            "realCriteria": sum(1 for e in entries if e["level"] in {"G", "D"} and e["kept"]),
            "realCriteriaG": sum(1 for e in entries if e["level"] == "G" and e["kept"]),
            "derived": " ".join(sorted(record.get("derived", {}))),
            "proposed": len(values), "kept": kept, "rejected": len(values) - kept,
            "costUsd": run.get("costUsd", ""), "durationMs": run.get("durationMs", ""),
            "numTurns": run.get("numTurns", ""), "inputTokens": run.get("inputTokens", ""),
            "outputTokens": run.get("outputTokens", ""), "remarks": record.get("remarks", "")[:300],
        })
    return rows


def rejection_rows(records: list[dict]) -> list[dict]:
    counts = defaultdict(int)
    for record in records:
        for motif, count in record.get("rejections", {}).items():
            counts[(record["category"], motif)] += count
    return [{"category": c, "motif": m, "values": n} for (c, m), n in sorted(counts.items())]


def cost_rows(runs: list[dict]) -> list[dict]:
    groups = defaultdict(list)
    for run in runs:
        groups[(run["category"], run["status"])].append(run)
    rows = []
    for (category, status), items in sorted(groups.items()):
        costs = [c for c in (number(r["costUsd"]) for r in items) if c is not None]
        durations = [d / 1000 for d in (number(r["durationMs"]) for r in items) if d is not None]
        rows.append({
            "category": category, "status": status, "runs": len(items),
            "costUsdTotal": f"{sum(costs):.4f}", "costUsdMean": mean(costs),
            "durationSecondsMean": mean(durations), "durationSecondsMax": f"{max(durations):.1f}" if durations else "",
            "numTurnsMean": mean([t for t in (number(r["numTurns"]) for r in items) if t is not None]),
            "inputTokensMean": mean([t for t in (number(r["inputTokens"]) for r in items) if t is not None]),
            "cacheReadInputTokensMean": mean([t for t in (number(r["cacheReadInputTokens"]) for r in items)
                                              if t is not None]),
            "outputTokensMean": mean([t for t in (number(r["outputTokens"]) for r in items) if t is not None]),
            "models": " ".join(sorted({m for r in items for m in r.get("modelsUsed", "").split()})),
            "cliVersions": " ".join(sorted({r["cliVersion"] for r in items if r.get("cliVersion")})),
        })
    return rows


def write_csv(path: Path, rows: list[dict]) -> None:
    with path.open("w", encoding="utf-8", newline="") as handle:
        if not rows:
            return
        writer = csv.DictWriter(handle, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--artefacts", type=Path, required=True, help="--out directory of collect.py")
    parser.add_argument("--csv-dir", type=Path, required=True, help="directory of the summary CSV files")
    args = parser.parse_args(argv)
    records = load_controlled(args.artefacts)
    args.csv_dir.mkdir(parents=True, exist_ok=True)
    write_csv(args.csv_dir / "coverage.csv", coverage_rows(records))
    write_csv(args.csv_dir / "products.csv", product_rows(records))
    write_csv(args.csv_dir / "rejections.csv", rejection_rows(records))
    write_csv(args.csv_dir / "costs.csv", cost_rows(load_runs(args.artefacts)))
    print(f"{len(records)} controlled product(s) summarised to {args.csv_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
