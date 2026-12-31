#!/usr/bin/env python3
"""Do the criteria of an ImpactScore matrix tell products apart? Measures behind GOU-5821.

Reads the <vertical>-products.csv and <vertical>-weights.csv written by ImpactScoreSimulationTest (module api) and
prints Markdown:
- TV: share of the network standby values that are exactly 2 W, share of HDR classes in G, rank correlation of the
  HDR and SDR consumptions (watts, watts per screen area, within one diagonal), rating without the two criteria;
- dishwasher: rank correlation of the energy class and the efficiency index, rating with the index alone.

Every figure is about the products rated in V2, and names how many of them have the value. Standard library only.

  mvn --offline -pl api -am test -Dtest=ImpactScoreSimulationTest -Dsurefire.failIfNoSpecifiedTests=false \
      -Dimpactscore.simulation.input=<export> -Dimpactscore.simulation.output=<output> \
      -Dimpactscore.simulation.verticals=tv,dishwasher
  python3 scripts/impactscore/criteria_separation_report.py --input <output>

An open data input stores neither the former scores nor the values of the latest aggregation rules: add
-Dimpactscore.simulation.fidelity-waived=tv,dishwasher and -Dimpactscore.simulation.reparse=<attributes>, with
POWER_CONSUMPTION_OFF,POWER_CONSUMPTION_STANDBY,POWER_CONSUMPTION_STANDBY_NETWORKD,MINGUARANTEEDSUPPORTYEARS.
"""

import argparse
import csv
import statistics
from collections import Counter
from pathlib import Path

# v2.minRealCriteriaCount of the two verticals; rate() is checked against the engine before any variant
MIN_CRITERIA = 2
HDR_CLASS, STANDBY = "CLASSE_ENERGY_HDR", "POWER_CONSUMPTION_STANDBY_NETWORKD"
HDR_WATTS, SDR_WATTS, DIAGONAL = "POWER_CONSUMPTION_HDR", "POWER_CONSUMPTION_SDR", "DIAGONALE_POUCES"
CLASS, INDEX = "CLASSE_ENERGY", "ENERGY_EFFICIENCY_INDEX"


def num(value):
    return None if value in (None, "") else float(value)


def ranks(values):
    """Average ranks: tied values share the mean of their ranks."""
    order = sorted(range(len(values)), key=values.__getitem__)
    result = [0.0] * len(values)
    start = 0
    while start < len(order):
        end = start
        while end < len(order) and values[order[end]] == values[order[start]]:
            end += 1
        for i in order[start:end]:
            result[i] = (start + end - 1) / 2
        start = end
    return result


def spearman(pairs):
    """Rank correlation of (x, y) pairs, None when one side is constant."""
    left, right = (ranks(list(side)) for side in zip(*pairs))
    if len(set(left)) < 2 or len(set(right)) < 2:
        return None
    return statistics.correlation(left, right)


class Vertical:
    def __init__(self, folder, name):
        with open(folder / f"{name}-weights.csv", encoding="utf-8") as file:
            lines = list(csv.DictReader(file))
        self.name = name
        self.weights = {line["criterion"]: float(line["v2_weight"]) for line in lines if num(line["v2_weight"])}
        self.threshold = float(lines[0]["v2_threshold"])
        with open(folder / f"{name}-products.csv", encoding="utf-8") as file:
            self.cohort = [row for row in csv.DictReader(file) if row["v2_status"]]
        self.rated = [row for row in self.cohort if row["v2_status"] == "RATED"]
        for row in self.cohort:
            score = self.rate(row, self.weights)
            if (score is None) != (row["v2_status"] != "RATED") or (
                    score is not None and abs(score - float(row["v2_value"])) > 1e-6):
                raise SystemExit(f"{name} {row['id']}: {score} here, {row['v2_status']} {row['v2_value']} in the engine")

    def rate(self, row, weights):
        """V2 score out of 20 for these weights, None when not rated."""
        known = {key: float(row[f"v2:{key}"]) for key in weights if row[f"v2:{key}"] != ""}
        share = sum(weights[key] for key in known)
        if len(known) < MIN_CRITERIA or share / sum(weights.values()) < self.threshold - 1e-9:
            return None
        return 4 * sum(weights[key] * value for key, value in known.items()) / share

    def known(self, *keys):
        """Raw values of the rated products that have all of them."""
        rows = [[row[f"raw:{key}"] for key in keys] for row in self.rated]
        return [row for row in rows if "" not in row]

    def variant(self, label, weights):
        before = {row["id"]: float(row["v2_value"]) for row in self.rated}
        after = {row["id"]: score for row in self.cohort if (score := self.rate(row, weights)) is not None}
        both = sorted(before.keys() & after.keys())
        change = [after[key] - before[key] for key in both]
        top = [set(sorted(scores, key=lambda key: (-scores[key], int(key)))[:10]) for scores in (before, after)]
        size = [abs(value) for value in change]
        cells = [label, len(before.keys() - after.keys()), len(after.keys() - before.keys()),
                 f"{statistics.median(change):+.2f}", f"{statistics.median(size):.2f}",
                 f"{statistics.quantiles(size, n=20)[18]:.2f}", f"{max(size):.2f}",
                 f"{spearman([(before[key], after[key]) for key in both]):.3f}", f"{len(top[0] & top[1])}/10"]
        print("| " + " | ".join(map(str, cells)) + " |")


def share(count, total):
    return f"{count} / {total} ({100 * count / total:.1f} %)"


def variant_header():
    print("\n| Variant | Ratings lost | gained | Change, median | Absolute change, median | p95 | max | Spearman | Top 10 kept |")
    print("|---|--:|--:|--:|--:|--:|--:|--:|--:|")


def spread(values):
    count = Counter(values)
    value, size = count.most_common(1)[0]
    return f"{len(count)} distinct values, the most frequent ({value:g}) on {share(size, len(values))}"


def tv(folder):
    vertical = Vertical(folder, "tv")
    total = len(vertical.rated)
    print(f"## TV: {total} rated\n")
    standby = [float(row[0]) for row in vertical.known(STANDBY)]
    print(f"- Network standby known: {share(len(standby), total)}. Exactly 2 W: "
          f"{share(sum(value == 2 for value in standby), len(standby))}. Below 2 W: "
          f"{share(sum(value < 2 for value in standby), len(standby))}. Above: "
          f"{share(sum(value > 2 for value in standby), len(standby))}. {spread(standby)}.")
    classes = Counter(row[0] for row in vertical.known(HDR_CLASS))
    print(f"- HDR class known: {share(classes.total(), total)}. G: {share(classes['G'], classes.total())}. "
          + ", ".join(f"{key} {classes[key]}" for key in sorted(classes)) + ".")
    watts = [[float(value) for value in row] for row in vertical.known(HDR_WATTS, SDR_WATTS, DIAGONAL)]
    print(f"- HDR watts known, with SDR watts and diagonal: {share(len(watts), total)}. "
          f"{spread([hdr for hdr, _, _ in watts])}.")
    print(f"- Spearman, HDR W and SDR W: {spearman([(hdr, sdr) for hdr, sdr, _ in watts]):.3f}.")
    density = [(hdr / size ** 2, sdr / size ** 2) for hdr, sdr, size in watts]
    print(f"- Spearman, HDR and SDR watts per screen area: {spearman(density):.3f}. HDR watts per screen area and diagonal: "
          f"{spearman([(hdr, size) for (hdr, _), (_, _, size) in zip(density, watts)]):.3f}.")
    sizes = Counter(size for _, _, size in watts)
    parts = []
    for size, count in sorted(sizes.items()):
        if count >= 50:
            value = spearman([(hdr, sdr) for hdr, sdr, other in watts if other == size])
            parts.append(f'{size:g}" {value:.2f} ({count})')
    print("- Spearman, HDR W and SDR W within one diagonal (50 TVs or more): " + ", ".join(parts) + ".")
    variant_header()
    drop = {HDR_CLASS, STANDBY}
    kept = {key: weight for key, weight in vertical.weights.items() if key not in drop}
    vertical.variant("without HDR class", {k: w for k, w in vertical.weights.items() if k != HDR_CLASS})
    vertical.variant("without network standby", {k: w for k, w in vertical.weights.items() if k != STANDBY})
    vertical.variant("without both", kept)


def dishwasher(folder):
    vertical = Vertical(folder, "dishwasher")
    total = len(vertical.rated)
    weights = vertical.weights
    print(f"\n## Dishwasher: {total} rated\n")
    pairs = [(row[0], float(row[1])) for row in vertical.known(CLASS, INDEX)]
    print(f"- Class and index both known: {share(len(pairs), total)}. Class only: "
          f"{len(vertical.known(CLASS)) - len(pairs)}. Index only: {len(vertical.known(INDEX)) - len(pairs)}.")
    # A is the best class and a low index is better: both grow together
    print(f"- Spearman, class and index: {spearman(pairs):.3f}. Weight of both: "
          f"{100 * (weights[CLASS] + weights[INDEX]) / sum(weights.values()):.1f} % (class "
          f"{100 * weights[CLASS] / sum(weights.values()):.1f} %).")
    classes = Counter(key for key, _ in pairs)
    print("- Classes: " + ", ".join(f"{key} {classes[key]}" for key in sorted(classes)) + ". Index: "
          + spread([value for _, value in pairs]) + ".")
    for key in sorted(classes):
        values = [value for other, value in pairs if other == key]
        print(f"  - {key}: index {min(values):g} to {max(values):g}, {len(set(values))} distinct values")
    variant_header()
    alone = {key: weight for key, weight in weights.items() if key != CLASS}
    vertical.variant("index alone, class weight spread pro rata", alone)
    vertical.variant("index alone, with the class weight", {**alone, INDEX: weights[INDEX] + weights[CLASS]})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", type=Path, required=True, help="output folder of ImpactScoreSimulationTest")
    options = parser.parse_args()
    tv(options.input)
    dishwasher(options.input)
