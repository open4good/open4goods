#!/usr/bin/env python3
"""Fichiers de police des variantes typographiques de la phase 3 DA (GOU-3623).

Entrée : les fichiers variables de google/fonts (licence OFL), téléchargés hors dépôt :
  ofl/hankengrotesk/HankenGrotesk[wght].ttf, ofl/hankengrotesk/HankenGrotesk-Italic[wght].ttf
  ofl/sourceserif4/SourceSerif4[opsz,wght].ttf
  ofl/bricolagegrotesque/BricolageGrotesque[opsz,wdth,wght].ttf
Sortie : des woff2 en sous-ensemble latin + latin-ext (plages Unicode de Google Fonts),
un fichier `poids.json` (octets par fichier) et les descripteurs du repli ajusté.

Usage : python3 -I polices-typo.py <dossier des ttf> <dossier de sortie>
Dépendances : fonttools, brotli.
"""

import io
import json
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

# Plages Unicode des sous-ensembles « latin » et « latin-ext » de Google Fonts.
LATIN = (
    "U+0000-00FF,U+0131,U+0152-0153,U+02BB-02BC,U+02C6,U+02DA,U+02DC,U+0304,U+0308,"
    "U+0329,U+2000-206F,U+20AC,U+2122,U+2191,U+2193,U+2212,U+2215,U+FEFF,U+FFFD"
)
LATIN_EXT = (
    "U+0100-02BA,U+02BD-02C5,U+02C7-02CC,U+02CE-02D7,U+02DD-02FF,U+0304,U+0308,U+0329,"
    "U+1D00-1DBF,U+1E00-1E9F,U+1EF2-1EFF,U+2020,U+20A0-20AB,U+20AD-20C0,U+2113,"
    "U+2C60-2C7F,U+A720-A7FF"
)
# Fonctions OpenType gardées : celles de pyftsubset par défaut (kern, liga, ccmp, locl…),
# plus les chiffres tabulaires et alignés (prix, notes) et les formes capitales, quand la
# police les a. Petites capitales, chiffres elzéviriens et jeux stylistiques sont retirés.
FEATURES = subset.Options().layout_features + ["tnum", "lnum", "case"]

# (fichier de sortie, source, axes figés ou bornés, plages)
SORTIES = [
    # Variante A : Hanken Grotesk variable, un fichier.
    ("HankenGrotesk-var-100-900.woff2", "hanken", {}, "latin+ext"),
    ("HankenGrotesk-var-400-800.woff2", "hanken", {"wght": (400, 800)}, "latin+ext"),
    ("HankenGrotesk-var-400-700.woff2", "hanken", {"wght": (400, 700)}, "latin+ext"),
    ("HankenGrotesk-var-400-800-latin.woff2", "hanken", {"wght": (400, 800)}, "latin"),
    ("HankenGrotesk-Italic-var-400-700.woff2", "hanken-italique", {"wght": (400, 700)}, "latin+ext"),
    # Variante B : Hanken Grotesk statiques.
    ("HankenGrotesk-400.woff2", "hanken", {"wght": 400}, "latin+ext"),
    ("HankenGrotesk-500.woff2", "hanken", {"wght": 500}, "latin+ext"),
    ("HankenGrotesk-600.woff2", "hanken", {"wght": 600}, "latin+ext"),
    ("HankenGrotesk-700.woff2", "hanken", {"wght": 700}, "latin+ext"),
    ("HankenGrotesk-800.woff2", "hanken", {"wght": 800}, "latin+ext"),
    ("HankenGrotesk-Italic-400.woff2", "hanken-italique", {"wght": 400}, "latin+ext"),
    ("HankenGrotesk-400-latin.woff2", "hanken", {"wght": 400}, "latin"),
    ("HankenGrotesk-700-latin.woff2", "hanken", {"wght": 700}, "latin"),
    # Police de titre, candidate 1 : Source Serif 4, taille optique figée à 32 (titres).
    ("SourceSerif4-titre-600.woff2", "source", {"wght": 600, "opsz": 32}, "latin+ext"),
    ("SourceSerif4-titre-var-600-700.woff2", "source", {"wght": (600, 700), "opsz": 32}, "latin+ext"),
    # Police de titre, candidate 2 : Bricolage Grotesque, chasse normale, taille optique 36.
    ("BricolageGrotesque-titre-700.woff2", "bricolage", {"wght": 700, "opsz": 36, "wdth": 100}, "latin+ext"),
    ("BricolageGrotesque-titre-var-600-800.woff2", "bricolage", {"wght": (600, 800), "opsz": 36, "wdth": 100}, "latin+ext"),
]

SOURCES = {
    "hanken": "hankengrotesk__HankenGrotesk[wght].ttf",
    "hanken-italique": "hankengrotesk__HankenGrotesk-Italic[wght].ttf",
    "source": "sourceserif4__SourceSerif4[opsz,wght].ttf",
    "bricolage": "bricolagegrotesque__BricolageGrotesque[opsz,wdth,wght].ttf",
}

# Métriques de repli (capsize, @capsizecss/metrics 4.5.0) : xWidthAvg pondéré, unitsPerEm.
REPLIS = {"Arial": (913, 2048), "Roboto": (911, 2048)}


def unicodes(plages):
    texte = LATIN if plages == "latin" else LATIN + "," + LATIN_EXT
    return subset.parse_unicodes(texte)


def construire(source: Path, axes: dict, plages: str, sortie: Path) -> int:
    police = TTFont(source)
    if axes:
        police = instancer.instantiateVariableFont(police, axes, updateFontNames=False)
        tampon = io.BytesIO()  # relecture : le sous-ensemble échoue sur l'instance en mémoire
        police.save(tampon)
        police = TTFont(io.BytesIO(tampon.getvalue()))
    options = subset.Options()
    options.flavor = "woff2"
    options.layout_features = FEATURES
    options.name_IDs = [0, 1, 2, 3, 4, 5, 6]  # copyright, noms, version (attribution OFL)
    options.notdef_outline = True
    options.hinting = False
    sous = subset.Subsetter(options)
    sous.populate(unicodes=unicodes(plages))
    sous.subset(police)
    police.flavor = "woff2"
    police.save(sortie)
    return sortie.stat().st_size


def repli(source: Path) -> dict:
    """Descripteurs @font-face d'un repli local ajusté (méthode de fontaine / capsize)."""
    police = TTFont(source)
    upm = police["head"].unitsPerEm
    hhea = police["hhea"]
    # xWidthAvg pondéré de capsize pour Hanken Grotesk Regular (450 / 1000).
    largeur = 450 / upm
    res = {}
    for nom, (x_avg, upm_repli) in REPLIS.items():
        ajust = largeur / (x_avg / upm_repli)
        res[nom] = {
            "size-adjust": f"{ajust * 100:.2f}%",
            "ascent-override": f"{hhea.ascent / upm / ajust * 100:.2f}%",
            "descent-override": f"{abs(hhea.descent) / upm / ajust * 100:.2f}%",
            "line-gap-override": f"{hhea.lineGap / upm / ajust * 100:.2f}%",
        }
    return res


def main():
    entree, sortie = Path(sys.argv[1]), Path(sys.argv[2])
    sortie.mkdir(parents=True, exist_ok=True)
    poids = {}
    for nom, src, axes, plages in SORTIES:
        poids[nom] = construire(entree / SOURCES[src], axes, plages, sortie / nom)
        print(f"{nom:48} {poids[nom] / 1024:7.1f} Kio")
    rapport = {"octets": poids, "repli_hanken": repli(entree / SOURCES["hanken"])}
    (sortie / "poids.json").write_text(json.dumps(rapport, indent=2, ensure_ascii=False) + "\n")
    print(json.dumps(rapport["repli_hanken"], indent=2))


if __name__ == "__main__":
    main()
