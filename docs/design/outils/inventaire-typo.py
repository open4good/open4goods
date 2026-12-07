#!/usr/bin/env python3
"""Inventaire des graisses et des tailles de police demandées par le code du site (GOU-3623).

Compte, dans `frontend/app/` (fichiers .vue, .sass, .scss, .css, .ts) :
- les déclarations `font-weight` (CSS, Sass, styles en ligne) par valeur ;
- les classes Vuetify `font-weight-*` ;
- les classes de typographie (`text-h1`, `text-body-1`, `text-title-large`…) ;
- les déclarations `font-size` par valeur.
Une occurrence = une ligne de source. Sortie : Markdown sur la sortie standard.

Usage : python3 -I docs/design/outils/inventaire-typo.py [racine du dépôt]
"""

import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

EXTENSIONS = {".vue", ".sass", ".scss", ".css", ".ts"}
# Valeurs des classes Vuetify font-weight-* (vuetify/lib/styles/settings/_variables.scss).
CLASSES_GRAISSE = {
    "thin": "100", "light": "300", "regular": "400", "medium": "500",
    "semibold": "600", "bold": "700", "extrabold": "800", "black": "900",
}
MOTS_CLES = {"normal": "400", "bold": "700"}

RE_GRAISSE = re.compile(r"font-weight\s*:\s*([^;\n'\"}]+)", re.I)
RE_GRAISSE_JS = re.compile(r"fontWeight\s*:\s*['\"]?(\d{3}|bold|normal)", re.I)
RE_CLASSE_GRAISSE = re.compile(r"(?<![\w-])font-weight-(thin|light|regular|medium|semibold|bold|extrabold|black)(?![\w-])")
RE_CLASSE_TYPO = re.compile(
    r"(?<![\w-])text-(h[1-6]|subtitle-[12]|body-[12]|caption|overline|button"
    r"|(?:display|headline|title|body|label)-(?:large|medium|small))(?![\w-])"
)
RE_TAILLE = re.compile(r"font-size\s*:\s*([^;\n'\"}]+)", re.I)


def zone(chemin: Path, racine: Path) -> str:
    """Regroupe par dossier de premier niveau sous app/ (components/<dossier>, pages/<dossier>)."""
    parties = chemin.relative_to(racine).parts
    return "/".join(parties[:2]) if len(parties) > 2 else parties[0]


def main():
    depot = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    racine = depot / "frontend" / "app"
    graisses, classes_typo, tailles = Counter(), Counter(), Counter()
    graisse_par_zone = defaultdict(Counter)
    for chemin in sorted(racine.rglob("*")):
        if chemin.suffix not in EXTENSIONS or "public" in chemin.parts:
            continue
        for ligne in chemin.read_text(encoding="utf-8", errors="replace").splitlines():
            valeurs = [v.strip().lower().replace("!important", "").strip() for v in RE_GRAISSE.findall(ligne)]
            valeurs += [v.lower() for v in RE_GRAISSE_JS.findall(ligne)]
            valeurs += [CLASSES_GRAISSE[c] for c in RE_CLASSE_GRAISSE.findall(ligne)]
            for v in valeurs:
                v = MOTS_CLES.get(v, v)
                graisses[v] += 1
                graisse_par_zone[v][zone(chemin, racine)] += 1
            classes_typo.update(RE_CLASSE_TYPO.findall(ligne))
            tailles.update(t.strip() for t in RE_TAILLE.findall(ligne))

    print("## Graisses demandées (lignes de source)\n")
    print("| Graisse | Occurrences | Zones principales |")
    print("|---|---|---|")
    for v, n in sorted(graisses.items(), key=lambda kv: (-kv[1], kv[0])):
        zones = ", ".join(f"{z} ({c})" for z, c in graisse_par_zone[v].most_common(4))
        print(f"| {v} | {n} | {zones} |")
    print(f"\nTotal : {sum(graisses.values())} occurrences.\n")
    print("## Classes de typographie Vuetify employées\n")
    print("| Classe | Occurrences |")
    print("|---|---|")
    for c, n in classes_typo.most_common():
        print(f"| text-{c} | {n} |")
    print(f"\n## Tailles de police déclarées : {len(tailles)} valeurs distinctes, {sum(tailles.values())} déclarations\n")
    print("| Valeur | Occurrences |")
    print("|---|---|")
    for t, n in tailles.most_common(25):
        print(f"| `{t}` | {n} |")


if __name__ == "__main__":
    main()
