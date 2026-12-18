#!/usr/bin/env python3
"""Report of the BRAND_RELIABILITY simulation before activation (GOU-4410, study GOU-3874).

Reads products.csv written by BrandReliabilitySimulationTest (module api): one row per product of the export, with
the stored ImpactScore, the V2 score recomputed flag off ("off") and flag on ("on"), and the brand value. Writes:
- the Markdown tables of the report to --markdown;
- the CSV of the changes to --csv: every rated product entering or leaving the top 10 or the p90, plus the
  largest score changes of each vertical.

Standard library only. Usage:
  python3 scripts/impactscore/brand_reliability_report.py --input <simulation output>/products.csv \
      --markdown <file.md> --csv docs/impactscore/simulation/part-marque-<date>-ecarts.csv
"""

import argparse
import csv
import statistics
from collections import Counter, defaultdict

NAMES = {
    "air-conditioner": "Climatiseurs",
    "dishwasher": "Lave-vaisselle",
    "freezer": "Congélateurs",
    "oven": "Fours",
    "refrigerator": "Réfrigérateurs",
    "smartphones": "Smartphones",
    "tv": "TV",
    "washing-machine": "Lave-linge",
    "wine-cooler": "Caves à vin",
}
# v2.brandCriteriasPonderation of the vertical YAML files (GOU-4406)
WEIGHTS = defaultdict(lambda: 0.05, {"air-conditioner": 0.0})
# Bands of the coverage C asked by the CTO review of GOU-4406; the lowest threshold is 0.40 (washing machines)
BANDS = [("0,4-0,6", 0.4, 0.6), ("0,6-0,8", 0.6, 0.8), ("0,8-1", 0.8, 1.0 + 1e-9)]
FIDELITY_TOLERANCE = 0.05
LARGEST = 20


def num(value):
    return float(value) if value not in ("", None) else None


def fr(value, digits=2):
    if value is None:
        return "-"
    return f"{value:.{digits}f}".replace(".", ",")


def pct(part, total):
    return "-" if total == 0 else f"{100 * part / total:.1f} %".replace(".", ",")


def quantile(values, q):
    ordered = sorted(values)
    if not ordered:
        return None
    position = (len(ordered) - 1) * q
    low = int(position)
    high = min(low + 1, len(ordered) - 1)
    return ordered[low] + (ordered[high] - ordered[low]) * (position - low)


def band(coverage):
    for label, low, high in BANDS:
        if coverage is not None and low - 1e-9 <= coverage < high:
            return label
    return "< 0,4"


def ranks(rows, key):
    """Competition rank (1 = best) and top-10 membership, ties broken on the GTIN."""
    ordered = sorted(rows, key=lambda r: (-r[key], r["gtin"]))
    rank = {}
    position = 0
    previous = None
    for i, row in enumerate(ordered):
        if row[key] != previous:
            position = i + 1
            previous = row[key]
        rank[row["gtin"]] = position
    top = {row["gtin"] for row in ordered[:10]}
    return rank, top


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True)
    parser.add_argument("--markdown", required=True)
    parser.add_argument("--csv", required=True)
    args = parser.parse_args()

    by_vertical = defaultdict(list)
    with open(args.input, encoding="utf-8") as f:
        for row in csv.DictReader(f):
            for key in ("stored_value", "stored_coverage", "reliability", "off_value", "on_value", "off_coverage",
                        "on_coverage"):
                row[key] = num(row[key])
            by_vertical[row["vertical"]].append(row)

    out = []
    summary = []
    bands_md = []
    fixed_md = []
    changes = []
    for vertical in sorted(by_vertical):
        rows = by_vertical[vertical]
        name = NAMES.get(vertical, vertical)
        w = WEIGHTS[vertical]
        rated_off = [r for r in rows if r["off_status"] == "RATED" and r["off_value"] is not None]
        rated_on = [r for r in rows if r["on_status"] == "RATED" and r["on_value"] is not None]
        status_changes = sum(1 for r in rows if r["off_status"] != r["on_status"])
        coverage_changes = sum(1 for r in rows if (r["off_coverage"] is None) != (r["on_coverage"] is None)
                               or (r["off_coverage"] is not None and abs(r["off_coverage"] - r["on_coverage"]) > 1e-9))
        valued = [r for r in rated_on if r["brand_outcome"] == "valued"]
        outcomes = Counter(r["brand_outcome"] for r in rated_on)
        families = Counter(r["family"] for r in valued)
        proline = [r for r in rows if (r["brand"] or "").upper() == "PROLINE"]
        proline_valued = sum(1 for r in proline if r["brand_outcome"] == "valued")

        # Fidelity: the off run against the stored score
        stored = [r for r in rows if r["stored_status"] == "RATED" and r["stored_value"] is not None]
        reproduced = sum(1 for r in stored if r["off_value"] is not None
                         and abs(r["off_value"] - r["stored_value"]) <= FIDELITY_TOLERANCE)

        off_values = [r["off_value"] for r in rated_off]
        on_values = [r["on_value"] for r in rated_on]
        rank_off, top_off = ranks(rated_off, "off_value")
        rank_on, top_on = ranks(rated_on, "on_value")
        p90_off = quantile(off_values, 0.9)
        p90_on = quantile(on_values, 0.9)

        summary.append(
            f"| {name} | {len(rated_off)} | {len(rated_on)} | {status_changes} | {len(valued)} "
            f"({pct(len(valued), len(rated_on))}) | {fr(statistics.fmean(off_values) if off_values else None)} → "
            f"{fr(statistics.fmean(on_values) if on_values else None)} | "
            f"{len(top_off - top_on)} | {pct(reproduced, len(stored))} |")

        out.append(f"### {name} (`{vertical}`, w = {fr(w)})\n")
        out.append(f"- Cohorte de l'export (offre, non exclu) : {len(rows)} ; notés drapeau éteint : {len(rated_off)}, "
                   f"allumé : {len(rated_on)} ; changements de statut : **{status_changes}** ; C modifié : "
                   f"{coverage_changes}.")
        out.append(f"- Fidélité (drapeau éteint contre la note stockée, à {fr(FIDELITY_TOLERANCE)}) : "
                   f"{reproduced}/{len(stored)} ({pct(reproduced, len(stored))}).")
        out.append(f"- Notés avec une valeur de marque : **{len(valued)}** ({pct(len(valued), len(rated_on))}), "
                   f"par famille : " + (", ".join(f"{k} {v}" for k, v in sorted(families.items())) or "aucune")
                   + ".")
        out.append("- Notés sans valeur, par motif : "
                   + ", ".join(f"{k} {v}" for k, v in sorted(outcomes.items()) if k != "valued") + ".")
        out.append(f"- Proline : {len(proline)} produit(s) de la cohorte, {proline_valued} avec une valeur.")
        out.append("")
        out.append("| | Moyenne | p10 | p50 | p90 |")
        out.append("|---|---|---|---|---|")
        for label, values in (("Avant (drapeau éteint)", off_values), ("Après (drapeau allumé)", on_values)):
            out.append(f"| {label} | {fr(statistics.fmean(values) if values else None)} | "
                       f"{fr(quantile(values, 0.1))} | {fr(quantile(values, 0.5))} | {fr(quantile(values, 0.9))} |")
        out.append("")

        # Top 10
        by_gtin = {r["gtin"]: r for r in rated_on}
        out.append("| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |")
        out.append("|---|---|---|---|---|---|---|")
        before = sorted(rated_off, key=lambda r: (-r["off_value"], r["gtin"]))[:10]
        after = sorted(rated_on, key=lambda r: (-r["on_value"], r["gtin"]))[:10]
        for i in range(max(len(before), len(after))):
            b = before[i] if i < len(before) else None
            a = after[i] if i < len(after) else None
            out.append(f"| {i + 1} | {b['brand'] + ' ' + b['model'] if b else '-'} | {fr(b['off_value']) if b else '-'} | "
                       f"{a['brand'] + ' ' + a['model'] if a else '-'} | {fr(a['on_value']) if a else '-'} | "
                       f"{fr(a['on_coverage']) if a else '-'} | "
                       f"{(a['brand'] + ' (' + fr(a['reliability'], 0) + ')') if a and a['reliability'] is not None else '-'} |")
        entering = sorted(top_on - top_off)
        leaving = sorted(top_off - top_on)
        out.append("")
        out.append(f"- Top 10 : {len(entering)} entrant(s), {len(leaving)} sortant(s).")
        out.append("")

        # Counterfactual: a fixed brand weight, S' = (1 - w) S + w R whatever C (review of GOU-4406)
        fixed = [dict(r, fixed_value=(1 - w) * r["off_value"] + w * r["reliability"] / 10.0
                      if r["brand_outcome"] == "valued" else r["off_value"]) for r in rated_on]
        _, top_fixed = ranks(fixed, "fixed_value")
        p90_fixed = quantile([r["fixed_value"] for r in fixed], 0.9)
        fixed_p90 = sum(1 for r in fixed if (r["on_value"] >= p90_on) != (r["fixed_value"] >= p90_fixed))
        out.append(f"- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent "
                   f"pour {len(top_on - top_fixed)} produit(s), appartenance au p90 différente pour {fixed_p90}.")
        out.append(f"- Fiabilité des produits avec valeur, sur 20 : moyenne "
                   f"{fr(statistics.fmean(r['reliability'] / 10.0 for r in valued) if valued else None)} ; "
                   f"note moyenne avant de ces produits : "
                   f"{fr(statistics.fmean(r['off_value'] for r in valued) if valued else None)}.")
        out.append("")
        fixed_md.append(f"| {name} | {len(top_on - top_fixed)} | {fixed_p90} |")

        # Coverage bands
        bands_md.append(f"| {name} | " + " | ".join(
            band_cell(rated_on, label, w, rank_off, rank_on, top_off, top_on, p90_off, p90_on)
            for label, _, _ in BANDS) + " |")

        # Changes CSV
        moved = []
        for r in rated_on:
            delta = r["on_value"] - r["off_value"]
            in_top = (r["gtin"] in top_off, r["gtin"] in top_on)
            in_p90 = (r["off_value"] >= p90_off, r["on_value"] >= p90_on)
            moved.append((abs(delta), r, delta, in_top, in_p90))
        largest = {id(m[1]) for m in sorted(moved, key=lambda m: -m[0])[:LARGEST]}
        for size, r, delta, in_top, in_p90 in sorted(moved, key=lambda m: -m[0]):
            if in_top[0] != in_top[1] or in_p90[0] != in_p90[1] or id(r) in largest:
                coverage = r["on_coverage"]
                changes.append([vertical, r["gtin"], r["brand"], r["model"], r["family"],
                                fmt(r["reliability"]), fmt(coverage), band(coverage),
                                fmt(effective(w, coverage) if r["brand_outcome"] == "valued" else None),
                                fmt(r["off_value"]), fmt(r["on_value"]), fmt(delta),
                                rank_off.get(r["gtin"]), rank_on.get(r["gtin"]), in_top[0], in_top[1],
                                in_p90[0], in_p90[1]])

    with open(args.markdown, "w", encoding="utf-8") as f:
        f.write("## Synthèse\n\n")
        f.write("| Verticale | Notés avant | Notés après | Statuts changés | Notés avec valeur de marque | "
                "Moyenne avant → après | Top 10 recomposé (sortants) | Fidélité |\n")
        f.write("|---|---|---|---|---|---|---|---|\n")
        f.write("\n".join(summary) + "\n\n")
        f.write("## Par tranche de couverture C\n\n")
        f.write("Par tranche : notés (dont avec valeur de marque) ; poids effectif moyen de la marque "
                "`w / ((1 − w) C + w)` ; écart de note moyen dû à la marque (produits avec valeur) ; "
                "entrées ou sorties du top 10 et du p90.\n\n")
        f.write("| Verticale | " + " | ".join(f"C {label}" for label, _, _ in BANDS) + " |\n")
        f.write("|---|" + "---|" * len(BANDS) + "\n")
        f.write("\n".join(bands_md) + "\n\n")
        f.write("## Règle V2 contre poids fixe\n\n")
        f.write("Produits dont l'appartenance au top 10 ou au p90 diffère entre la règle V2 (poids effectif "
                "`w / ((1 − w) C + w)`) et un poids fixe `(1 − w) S + w R`.\n\n")
        f.write("| Verticale | Top 10 | p90 |\n|---|---|---|\n")
        f.write("\n".join(fixed_md) + "\n\n")
        f.write("## Par verticale\n\n")
        f.write("\n".join(out) + "\n")

    with open(args.csv, "w", encoding="utf-8", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["vertical", "gtin", "brand", "model", "family", "reliability", "coverage", "coverage_band",
                         "brand_effective_weight", "score_before", "score_after", "delta", "rank_before",
                         "rank_after", "top10_before", "top10_after", "p90_before", "p90_after"])
        writer.writerows(changes)


def effective(w, coverage):
    return w / ((1 - w) * coverage + w) if coverage is not None else None


def fmt(value):
    return "" if value is None else f"{value:.4f}"


def band_cell(rated_on, label, w, rank_off, rank_on, top_off, top_on, p90_off, p90_on):
    rows = [r for r in rated_on if band(r["on_coverage"]) == label]
    if not rows:
        return "-"
    valued = [r for r in rows if r["brand_outcome"] == "valued"]
    weights = [effective(w, r["on_coverage"]) for r in valued]
    deltas = [r["on_value"] - r["off_value"] for r in valued]
    top = sum(1 for r in rows if (r["gtin"] in top_off) != (r["gtin"] in top_on))
    p90 = sum(1 for r in rows if (r["off_value"] >= p90_off) != (r["on_value"] >= p90_on))
    return (f"{len(rows)} ({len(valued)}) ; w eff. {fr(statistics.fmean(weights) if weights else None, 3)} ; "
            f"Δ {fr(statistics.fmean(deltas) if deltas else None, 2)} ; top 10 {top}, p90 {p90}")


if __name__ == "__main__":
    main()
