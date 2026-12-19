#!/usr/bin/env python3
"""Contrast of the score colours proposed by GOU-3624 (note and ImpactScore), WCAG 2.x formula.

Each colour is measured on the real backgrounds where it is laid: card and page surfaces of the
light theme (former palette ``nudger`` of ``frontend/config/theme/palettes.ts``, removed by
GOU-4552) and page, card and raised surfaces of the dark theme retained by Goulven on 07/12/2026
(dark A, petrol grey-blue, choice 2 A, ``couleurs-roles.json``; GOU-3853). Thresholds: 3:1 for a graphical object (pastille, gauge
segment, energy arrow), 4.5:1 for text.

Usage: ``python3 docs/design/outils/contraste_note.py [--json]``. Exit code 1 when a pair fails.
"""

from __future__ import annotations

import argparse
import json
import sys

# Backgrounds under a score: light palettes.ts (04/12/2026); dark A surfaces of couleurs-roles.json (choice 2 A).
BACKGROUNDS = {
    "clair": {"carte #FFFFFF": "#FFFFFF", "page #F4F4F4": "#F4F4F4"},
    "sombre": {
        "page #0F1A1F": "#0F1A1F",
        "carte #16232A": "#16232A",
        "surelevee #1E2D35": "#1E2D35",
    },
}

# Proposed score levels: one colour per level and per theme, carried by the pastille only.
LEVELS = {
    "excellent": {"clair": "#067A50", "sombre": "#3CCB8C"},
    "bon": {"clair": "#4D7C0F", "sombre": "#A3D95B"},
    "moyen": {"clair": "#B45309", "sombre": "#F5B544"},
    "faible": {"clair": "#B93815", "sombre": "#F7895E"},
    "non note": {"clair": "#667085", "sombre": "#98A2B3"},
}

# Ink of the digit and of the level word (text, 4.5:1).
INKS = {"clair": "#101828", "sombre": "#F8FAFC"}

# Colours measured as they are today, for the record (not proposed).
CURRENT = {
    "success #5BDB3B (note en liste)": "#5BDB3B",
    "warning #FFCD90 (note en liste)": "#FFCD90",
    "error #FF8479 (note en liste)": "#FF8479",
    "action #00DE9F": "#00DE9F",
}

# Official EU energy classes (palettes.ts energy-class-*), never recoloured; letter in dark ink.
ENERGY = {
    "A": "#00A651",
    "B": "#50B848",
    "C": "#BFD730",
    "D": "#FFF200",
    "E": "#FDB913",
    "F": "#F37021",
    "G": "#ED1C24",
}
ENERGY_INK = "#101828"


def _channel(value: int) -> float:
    c = value / 255
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def luminance(hex_colour: str) -> float:
    h = hex_colour.lstrip("#")
    r, g, b = (int(h[i : i + 2], 16) for i in (0, 2, 4))
    return 0.2126 * _channel(r) + 0.7152 * _channel(g) + 0.0722 * _channel(b)


def ratio(fg: str, bg: str) -> float:
    a, b = sorted((luminance(fg), luminance(bg)), reverse=True)
    return (a + 0.05) / (b + 0.05)


def measure() -> list[dict]:
    rows = []
    for theme, backgrounds in BACKGROUNDS.items():
        for bg_name, bg in backgrounds.items():
            for level, colours in LEVELS.items():
                rows.append(_row("pastille " + level, colours[theme], theme, bg_name, bg, 3.0))
            rows.append(_row("chiffre et mot (encre)", INKS[theme], theme, bg_name, bg, 4.5))
    for name, colour in CURRENT.items():
        for bg_name, bg in BACKGROUNDS["clair"].items():
            rows.append(_row("actuel " + name, colour, "clair", bg_name, bg, 4.5, proposed=False))
    for letter, colour in ENERGY.items():
        rows.append(_row("classe " + letter + " lettre encre (gras >= 18,66 px)", ENERGY_INK, "fleche", letter, colour, 3.0))
        for theme in ("clair", "sombre"):
            for bg_name, bg in BACKGROUNDS[theme].items():
                rows.append(_row("fleche classe " + letter, colour, theme, bg_name, bg, 3.0, proposed=False))
    return rows


def _row(subject, fg, theme, bg_name, bg, threshold, proposed=True):
    value = ratio(fg, bg)
    return {
        "sujet": subject,
        "couleur": fg,
        "theme": theme,
        "fond": bg_name,
        "ratio": round(value, 2),
        "seuil": threshold,
        "ok": value >= threshold,
        "propose": proposed,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--json", action="store_true", help="print the rows as JSON")
    args = parser.parse_args()
    rows = measure()
    if args.json:
        print(json.dumps(rows, ensure_ascii=False, indent=2))
    else:
        print("| Sujet | Couleur | Theme | Fond | Ratio | Seuil | OK |")
        print("|---|---|---|---|---|---|---|")
        for r in rows:
            ok = "oui" if r["ok"] else "NON"
            print(f"| {r['sujet']} | {r['couleur']} | {r['theme']} | {r['fond']} | {r['ratio']:.2f}:1 | {r['seuil']}:1 | {ok} |")
    failures = [r for r in rows if r["propose"] and not r["ok"]]
    for r in failures:
        print(f"ECHEC {r['sujet']} {r['couleur']} sur {r['fond']}: {r['ratio']}:1 < {r['seuil']}:1", file=sys.stderr)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
