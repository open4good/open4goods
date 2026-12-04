#!/usr/bin/env python3
"""Distribution of the score colours on the prod, per vertical, for each colour rule of GOU-3624.

Reads the aggregations saved in ``docs/design/maquettes/note-score/donnees/prod-2026-12-04.json``
(Elasticsearch connector, index ``products-moustik``) and prints, per vertical, how many products
would get each level:

- the rules live today (thirds of 20, 9 and 14, 8/11/14/17);
- option A, fixed thresholds on the score /20 (``SEUILS_A``);
- option B, rank in the category, with the V2 levels of the vertical YAML files.

Usage: ``python3 docs/design/outils/distribution_note.py [--markdown]``.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

DATA = Path(__file__).resolve().parents[1] / "maquettes/note-score/donnees/prod-2026-12-04.json"
LEVELS = ("excellent", "bon", "moyen", "faible")

# Each rule: lower bounds, best first. A bound must be one of the saved bucket bounds.
RULES = {
    "actuel tiers (6,67 / 13,33)": [("vert", 13.3333), ("peche", 6.6667), ("rouge", 0)],
    "actuel barre collante (9 / 14)": [("vert", 14), ("peche", 9), ("rouge", 0)],
    "actuel verdict V1 (8 / 11 / 14 / 17)": [("excellent", 17), ("bon", 14), ("correct", 11), ("passable", 8), ("insuffisant", 0)],
    "A propose (8 / 12 / 15)": [("excellent", 15), ("bon", 12), ("moyen", 8), ("faible", 0)],
    "A variante (7 / 11 / 14)": [("excellent", 14), ("bon", 11), ("moyen", 7), ("faible", 0)],
    "A variante (10 / 13 / 16)": [("excellent", 16), ("bon", 13), ("moyen", 10), ("faible", 0)],
}

# The proposed option A, used by the mock-ups.
SEUILS_A = RULES["A propose (8 / 12 / 15)"]
# The V2 position levels (verticals/src/main/resources/verticals/impactscores/*.yml).
RANG_B = [("excellent", 0.90), ("bon", 0.50), ("moyen", 0.10), ("faible", 0.0)]


def level_a(score: float) -> str:
    return next(name for name, bound in SEUILS_A if score >= bound)


def level_b(ranking: int, rated: int) -> str:
    better_than = ranking / (rated - 1) if rated > 1 else 0
    return next(name for name, bound in RANG_B if better_than >= bound)


def by_rule(bounds: list[float], counts: list[int], rule: list[tuple[str, float]]) -> dict[str, int]:
    result = {name: 0 for name, _ in rule}
    for low, count in zip(bounds[:-1], counts):
        name = next(n for n, bound in rule if low >= bound)
        result[name] += count
    return result


def compute(data: dict) -> dict:
    bounds = data["bornes_seuils"]
    known = set(bounds)
    for rule in RULES.values():
        missing = [b for _, b in rule if b not in known]
        if missing:
            raise SystemExit(f"bound not in the saved buckets: {missing}")
    out = {}
    for key, vertical in data["verticales"].items():
        rules = {name: by_rule(bounds, vertical["seuils"], rule) for name, rule in RULES.items()}
        rules["B rang (V2 : 10 / 50 / 90 %)"] = dict(vertical["rang"])
        out[key] = {"libelle": vertical["libelle"], "n": vertical["n"], "regles": rules}
    return out


def display(score: float) -> str:
    """The score as the site prints it: at most one decimal, French comma."""
    return f"{round(score, 1):g}".replace(".", ",")


def pct(part: int, total: int) -> str:
    return f"{round(100 * part / total)} %" if total else "-"


def print_markdown(result: dict) -> None:
    total = {}
    for vertical in result.values():
        for rule, counts in vertical["regles"].items():
            agg = total.setdefault(rule, {})
            for name, count in counts.items():
                agg[name] = agg.get(name, 0) + count
    n_total = sum(v["n"] for v in result.values())
    for rule in ("A propose (8 / 12 / 15)", "B rang (V2 : 10 / 50 / 90 %)"):
        print(f"\n### {rule}\n")
        print("| Verticale | Produits | " + " | ".join(LEVELS) + " |")
        print("|---|---|" + "---|" * len(LEVELS))
        for vertical in result.values():
            counts = vertical["regles"][rule]
            cells = [f"{counts.get(l, 0)} ({pct(counts.get(l, 0), vertical['n'])})" for l in LEVELS]
            print(f"| {vertical['libelle']} | {vertical['n']} | " + " | ".join(cells) + " |")
        cells = [f"{total[rule].get(l, 0)} ({pct(total[rule].get(l, 0), n_total)})" for l in LEVELS]
        print(f"| **Total** | {n_total} | " + " | ".join(cells) + " |")
    print("\n### Toutes les regles, total des 9 verticales\n")
    for rule, counts in total.items():
        parts = ", ".join(f"{name} {count} ({pct(count, n_total)})" for name, count in counts.items())
        print(f"- {rule} : {parts}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--markdown", action="store_true", help="print Markdown tables")
    args = parser.parse_args()
    data = json.loads(DATA.read_text(encoding="utf-8"))
    result = compute(data)
    if not args.markdown:
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 0
    print_markdown(result)
    print("\n### Produits des maquettes\n")
    print("| Produit | Note | Rang | A (seuils) | B (rang) |")
    print("|---|---|---|---|---|")
    for p in data["produits"]:
        n = data["verticales"][p["vertical"]]["cohorte"]
        better = 100 * p["ranking"] // (n - 1)
        print(f"| {p['nom']} | {display(p['note'])}/20 | mieux que {better} % | {level_a(p['note'])} | {level_b(p['ranking'], n)} |")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
