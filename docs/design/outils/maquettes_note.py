#!/usr/bin/env python3
"""Generate the HTML mock-ups of GOU-3624 (note and ImpactScore as a signature).

One self-contained file per mock-up under ``docs/design/maquettes/note-score/``: inline CSS,
product images inlined, no network; the only external file is the local Hanken Grotesk font of
the frontend. Data: ``donnees/prod-2026-12-04.json`` (prod, 04/12/2026). Colours: the proposed
levels of ``contraste_note.py``. Rules: ``distribution_note.py``.

Usage: ``python3 docs/design/outils/maquettes_note.py``. The HTML files are generated: edit this
script, not them.
"""

from __future__ import annotations

import base64
import html
import json
from pathlib import Path

from contraste_note import ENERGY, INKS, LEVELS
from distribution_note import LEVELS as ORDER, compute, display, level_a, level_b

ROOT = Path(__file__).resolve().parents[1] / "maquettes/note-score"
DATA = json.loads((ROOT / "donnees/prod-2026-12-04.json").read_text(encoding="utf-8"))
FONT = "../../../../frontend/app/public/fonts/HankenGrotesk/HankenGrotesk-Regular.woff2"
ITEMS = {"tv": "televiseurs", "washing-machine": "lave-linge", "dishwasher": "lave-vaisselle"}
WORDS_A = {"excellent": "Excellent", "bon": "Bon", "moyen": "Moyen", "faible": "Faible"}
WORDS_B = {"excellent": "Top 10 %", "bon": "Moitie haute", "moyen": "Moitie basse", "faible": "Bas du classement"}
SEGMENTS = {"excellent": 4, "bon": 3, "moyen": 2, "faible": 1}
PRODUCTS = {p["gtin"]: p for p in DATA["produits"]}
TV = ["8718863036853", "8806097967187", "8806097895534"]
WM = ["8806096057704", "4242005451739", "8806098652136"]
DW = ["4242005483068", "7333394145372", "5906006943691"]


def accents(text: str) -> str:
    """The data and labels are kept ASCII in Python; restore the French accents for display."""
    for plain, accented in (("Moitie", "Moitié"), ("televiseurs", "téléviseurs"),
                            ("Refrigerateurs", "Réfrigérateurs"), ("Televiseurs", "Téléviseurs"),
                            ("Congelateurs", "Congélateurs"), ("Caves a vin", "Caves à vin")):
        text = text.replace(plain, accented)
    return text


def esc(text: str) -> str:
    return html.escape(accents(text))


USED: set[str] = set()


def pic(gtin: str, size: int, fluid: bool = False) -> str:
    """A product image, inlined once per page as a CSS variable (see ``page``)."""
    USED.add(gtin)
    width = "100%" if fluid else f"{size}px"
    return (f'<span role="img" aria-label="" style="display:block;width:{width};aspect-ratio:1;max-width:{size}px;'
            f'background:#fff var(--img-{gtin}) center/contain no-repeat;border-radius:6px;flex:none"></span>')


def image_vars() -> str:
    out = []
    for gtin in sorted(USED):
        data = base64.b64encode((ROOT / "donnees/img" / f"{gtin}.jpg").read_bytes()).decode("ascii")
        out.append(f"--img-{gtin}:url(data:image/jpeg;base64,{data});")
    USED.clear()
    return ":root{" + "".join(out) + "}"


def euros(value: float) -> str:
    whole, cents = f"{value:.2f}".split(".")
    whole = f"{int(whole):,}".replace(",", " ")
    return f"{whole},{cents} €"


def info(gtin: str, rule: str = "B") -> dict:
    p = PRODUCTS[gtin]
    cohort = DATA["verticales"][p["vertical"]]["cohorte"]
    better = 100 * p["ranking"] // (cohort - 1)
    level = level_b(p["ranking"], cohort) if rule == "B" else level_a(p["note"])
    words = WORDS_B if rule == "B" else WORDS_A
    return {**p, "level": level, "better": better, "word": words[level], "items": ITEMS[p["vertical"]],
            "cohort": cohort, "display": display(p["note"])}


def rank_text(p: dict) -> str:
    """The rank in words; the bottom tenth is said as such rather than "better than 0 %"."""
    if p["better"] < 10:
        return f"parmi les 10 % les moins bien class\u00e9s des {esc(p['items'])} not\u00e9s"
    return f"mieux class\u00e9 que {p['better']} % des {esc(p['items'])} not\u00e9s"


# ---------------------------------------------------------------- components

def score(p: dict | None, size: str, shape: str, word: bool = True) -> str:
    """The single score component: shape A (pastille) or B (segmented gauge), three sizes."""
    if p is None:
        label = "ImpactScore : non noté"
        mark = '<span class="dot dot--none"></span>' if shape == "A" else _gauge(0)
        text = '<span class="num num--none">–</span>' + ('<span class="word">Non noté</span>' if word else "")
        return f'<span class="sc sc--{size} sc--{shape} lv-none" role="img" aria-label="{label}">{mark if shape == "A" else ""}{text}{mark if shape == "B" else ""}</span>'
    label = esc(f"ImpactScore {p['display']} sur 20, {p['word'].lower()} : mieux que {p['better']} % des {p['items']} notes")
    number = f'<span class="num">{p["display"]}</span><span class="max">/20</span>'
    words = f'<span class="word">{esc(p["word"])}</span>' if word else ""
    if shape == "A":
        inner = f'<span class="dot"></span>{number}{words}'
    else:
        inner = f'{number}{_gauge(SEGMENTS[p["level"]])}{words}'
    return f'<span class="sc sc--{size} sc--{shape} lv-{p["level"]}" role="img" aria-label="{label}" title="{label}">{inner}</span>'


def _gauge(filled: int) -> str:
    cells = "".join(f'<i class="{"on" if i < filled else "off"}"></i>' for i in range(4))
    return f'<span class="gauge" aria-hidden="true">{cells}</span>'


def energy(letter: str, size: str = "m") -> str:
    colour = ENERGY[letter]
    w, h = (34, 20) if size == "s" else (46, 26)
    return (f'<svg class="arrow" width="{w}" height="{h}" viewBox="0 0 46 26" role="img" aria-label="Classe énergie {letter}">'
            f'<path d="M1 1H33L45 13L33 25H1Z" fill="{colour}" stroke="#101828" stroke-width="1.2"/>'
            f'<text x="15" y="18.5" text-anchor="middle" font-size="16" font-weight="700" fill="#101828">{letter}</text></svg>')


def chip(text: str, icon: str = "") -> str:
    icons = {
        "repair": '<svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M22.7 19.3 13.6 10.2c.9-2.3.4-5-1.5-6.9-2-2-5-2.4-7.4-1.3l4.3 4.3-3 3-4.4-4.3C.4 7.4.9 10.4 2.9 12.4c1.9 1.9 4.6 2.4 6.9 1.5l9.1 9.1c.4.4 1 .4 1.4 0l2.3-2.3c.5-.4.5-1.1.1-1.4z"/></svg>',
        "durable": '<svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M12 2 4 5v6c0 5 3.4 9.7 8 11 4.6-1.3 8-6 8-11V5l-8-3zm-1.2 14.2-3.5-3.5 1.4-1.4 2.1 2.1 4.9-4.9 1.4 1.4-6.3 6.3z"/></svg>',
        "used": '<svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M12 4V1L8 5l4 4V6a6 6 0 1 1-6 6H4a8 8 0 1 0 8-8z"/></svg>',
    }
    return f'<span class="chip">{icons.get(icon, "")}{esc(text)}</span>'


def badges(p: dict) -> str:
    out = []
    if p.get("reparabilite") is not None:
        out.append(chip(f"Réparabilité {display(p['reparabilite'])}/10", "repair"))
    if p.get("durabilite") is not None:
        out.append(chip(f"Durabilité {display(p['durabilite'])}/10", "durable"))
    if "OCCASION" in p.get("etats", []):
        out.append(chip("Aussi en occasion", "used"))
    return "".join(out)


# ---------------------------------------------------------------- page frame

CSS = """
@font-face{font-family:"Hanken Grotesk";src:url("%(font)s") format("woff2");font-weight:400;font-display:swap}
*{box-sizing:border-box}
body{margin:0;font-family:"Hanken Grotesk",system-ui,-apple-system,"Segoe UI",sans-serif;color:#101828;background:#F4F4F4;line-height:1.45}
.theme{--page:#F4F4F4;--card:#FFFFFF;--ink:%(ink_l)s;--ink2:#475467;--line:#D0D5DD;--track:#667085;
 --excellent:%(ex_l)s;--bon:%(bo_l)s;--moyen:%(mo_l)s;--faible:%(fa_l)s;--none:%(no_l)s;background:var(--page);color:var(--ink)}
.theme--dark{--page:#0F172A;--card:#1E293B;--ink:%(ink_d)s;--ink2:#CBD5E1;--line:#334155;--track:#98A2B3;
 --excellent:%(ex_d)s;--bon:%(bo_d)s;--moyen:%(mo_d)s;--faible:%(fa_d)s;--none:%(no_d)s}
header.doc{padding:24px 16px 8px;max-width:1360px;margin:0 auto}
header.doc h1{font-size:24px;line-height:1.25;margin:0 0 8px;font-weight:700}
header.doc p{margin:4px 0;color:#475467;font-size:14px;max-width:880px}
.cols{display:grid;grid-template-columns:1fr;gap:16px;padding:8px 16px 24px;max-width:1360px;margin:0 auto}
@media (min-width:1024px){.cols{grid-template-columns:1fr 1fr}}
.col{min-width:0}.col>h2{font-size:18px;margin:8px 0 4px}
.col>p.lead{font-size:14px;color:#475467;margin:0 0 12px}
.theme{border-radius:12px;padding:12px;margin:0 0 12px;border:1px solid #D0D5DD}
.theme--dark{border-color:#0F172A}
.theme>h3{font-size:12px;letter-spacing:.04em;text-transform:uppercase;margin:0 0 12px;color:var(--ink2);font-weight:600}
.reco{max-width:1360px;margin:0 auto 32px;padding:0 16px}
.reco div{background:#FFFFFF;border:2px solid #101828;border-radius:12px;padding:16px}
.reco h2{margin:0 0 8px;font-size:18px}.reco p,.reco li{font-size:14px}
/* score component */
.sc{display:inline-flex;align-items:center;gap:6px;color:var(--ink);font-variant-numeric:tabular-nums;white-space:nowrap}
.sc .num{font-weight:700;letter-spacing:-.01em}.sc .max{color:var(--ink2)}.sc .word{font-weight:600;margin-left:4px}
.sc .dot{display:inline-block;border-radius:50%%;background:var(--lv);flex:none}
.sc .dot--none{background:transparent;border:2px dashed var(--none)}
.lv-excellent{--lv:var(--excellent)}.lv-bon{--lv:var(--bon)}.lv-moyen{--lv:var(--moyen)}.lv-faible{--lv:var(--faible)}.lv-none{--lv:var(--none)}
.sc--liste .num{font-size:16px}.sc--liste .max{font-size:12px}.sc--liste .dot{width:10px;height:10px}.sc--liste .word{font-size:13px}
.sc--carte{flex-wrap:wrap;row-gap:2px}.sc--carte .word{flex-basis:100%%;margin-left:0}.sc--carte .num{font-size:20px}.sc--carte .max{font-size:13px}.sc--carte .dot{width:12px;height:12px}.sc--carte .word{font-size:14px}
.sc--entete{gap:10px;flex-wrap:wrap;white-space:normal}.sc--entete .num{font-size:40px;font-weight:800;line-height:1}.sc--entete .max{font-size:18px}.sc--entete .dot{width:20px;height:20px}.sc--entete .word{font-size:18px;font-weight:700}
.gauge{display:inline-flex;gap:2px;margin-left:4px}
.gauge i{display:block;border-radius:2px}
.gauge i.on{background:var(--lv)}.gauge i.off{background:transparent;border:1px solid var(--track)}
.sc--liste .gauge i{width:9px;height:8px}.sc--carte .gauge i{width:12px;height:10px}.sc--entete .gauge i{width:22px;height:14px}
.num--none{color:var(--ink2)}
/* parts */
.chip{white-space:nowrap;display:inline-flex;align-items:center;gap:4px;font-size:12px;line-height:1;padding:5px 8px;border:1px solid var(--line);border-radius:999px;color:var(--ink);background:var(--card);margin:0 4px 4px 0}
.arrow{vertical-align:middle;flex:none}
.btn{display:inline-flex;align-items:center;justify-content:center;min-height:44px;padding:0 16px;border-radius:8px;background:#00DE9F;color:#101828;font-weight:700;font-size:15px;text-decoration:none;border:0}
.muted{color:var(--ink2);font-size:13px}
table.matrix{border-collapse:collapse;width:100%%}table.matrix td,table.matrix th{padding:8px 6px;border-bottom:1px solid var(--line);text-align:left;font-size:13px;vertical-align:middle}
table.matrix th{color:var(--ink2);font-weight:600}
"""


def page(title: str, intro: list[str], cols: list[tuple[str, str, str]], reco: str) -> str:
    style = CSS % {
        "font": FONT, "ink_l": INKS["clair"], "ink_d": INKS["sombre"],
        "ex_l": LEVELS["excellent"]["clair"], "bo_l": LEVELS["bon"]["clair"], "mo_l": LEVELS["moyen"]["clair"],
        "fa_l": LEVELS["faible"]["clair"], "no_l": LEVELS["non note"]["clair"],
        "ex_d": LEVELS["excellent"]["sombre"], "bo_d": LEVELS["bon"]["sombre"], "mo_d": LEVELS["moyen"]["sombre"],
        "fa_d": LEVELS["faible"]["sombre"], "no_d": LEVELS["non note"]["sombre"],
    }
    body = "".join(f'<section class="col"><h2>{h}</h2><p class="lead">{lead}</p>{content}</section>' for h, lead, content in cols)
    paragraphs = "".join(f"<p>{p}</p>" for p in intro)
    style += image_vars()
    return (f'<!doctype html>\n<!-- Fichier genere par docs/design/outils/maquettes_note.py (GOU-3624) : ne pas editer. -->\n'
            f'<html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
            f'<meta name="robots" content="noindex"><title>{title}</title><style>{style}</style></head><body>'
            f'<header class="doc"><h1>{title}</h1>{paragraphs}</header><main class="cols">{body}</main>'
            f'<aside class="reco"><div>{reco}</div></aside></body></html>\n')


def themed(content_fn, label: str = "") -> str:
    return "".join(f'<div class="theme{" theme--dark" if dark else ""}"><h3>{label}{"Sombre" if dark else "Clair"}</h3>{content_fn()}</div>'
                   for dark in (False, True))


SOURCE = ("Données : prod nudger.fr, index <code>products-moustik</code>, 04/12/2026 (connecteur Elasticsearch en lecture). "
          "Proposition seulement : rien n'est modifié sur le site.")


# ---------------------------------------------------------------- 01 component

def page_component() -> str:
    states = [info(g) for g in (WM[0], DW[1], WM[1], WM[2])]

    def matrix(shape: str):
        def build():
            blocks = []
            for size, name in (("liste", "Liste (rang\u00e9e, tableau) : chiffre seul, mot dans le libell\u00e9 accessible"),
                               ("carte", "Carte et comparateur"), ("entete", "En-t\u00eate de fiche")):
                items = "".join(f"<span>{score(p, size, shape, word=size != 'liste')}</span>" for p in states)
                items += f"<span>{score(None, size, shape, word=size != 'liste')}</span>"
                blocks.append(f'<p class="muted" style="margin:12px 0 6px">{name}</p>'
                              f'<div style="display:flex;flex-wrap:wrap;gap:12px 28px;align-items:center">{items}</div>')
            return "".join(blocks)
        return build

    cols = [
        ("Variante A : pastille ronde", "Une pastille de couleur avant le chiffre. Le chiffre et le mot restent en encre ; la couleur ne porte que le niveau.",
         themed(matrix("A"))),
        ("Variante B : jauge segmentée", "Le chiffre, puis une jauge de 4 segments : le nombre de segments pleins dit aussi le niveau, sans la couleur.",
         themed(matrix("B"))),
    ]
    reco = ("<h2>Recommandation : variante A (pastille)</h2><ul>"
            "<li>Le chiffre reste le signal principal (posture d'expert) ; la pastille de 10 à 20 px tient dans une rangée de 390 px sans retour à la ligne.</li>"
            "<li>Largeur fixe par taille : aucun décalage de mise en page (CLS) quand la note arrive.</li>"
            "<li>La jauge B dit le niveau sans la couleur, mais prend 50 à 100 px de plus et rappelle une batterie (registre gadget). "
            "La variante A compense par le mot (carte, en-tête, comparateur) et par le libellé accessible (liste).</li>"
            "<li>Contrastes mesurés par <code>docs/design/outils/contraste_note.py</code> : pastilles de 4,5:1 à 10,7:1 sur leurs fonds clair et sombre, encre 14:1 à 17,8:1.</li></ul>")
    intro = ["Composant unique de note (lot C de GOU-3618). Exemples réels, règle de couleur B (rang dans la catégorie) : "
             "LG F14X71WHST, BOSCH WUU28T69FR, ELECTROLUX E62LB200S, LG F51P12WH.", SOURCE]
    return page("Note et ImpactScore : un seul composant, deux formes", intro, cols, reco)


# ---------------------------------------------------------------- 02 colour rule

def page_rule() -> str:
    result = compute(DATA)

    def bars(rule: str) -> str:
        rows = []
        for vertical in result.values():
            counts = vertical["regles"][rule]
            total = sum(counts.values()) or 1
            segs = "".join(
                f'<span class="lv-{lvl}" style="display:block;height:16px;width:{100 * counts.get(lvl, 0) / total:.2f}%;background:var(--lv)" '
                f'title="{lvl} {counts.get(lvl, 0)}"></span>' for lvl in ORDER)
            note = " ; sous 100 : pastille neutre" if "B " in rule and vertical["n"] < 100 else ""
            pcts = " · ".join(f"{round(100 * counts.get(lvl, 0) / total)}" for lvl in ORDER)
            rows.append(f'<tr><th>{esc(vertical["libelle"])}<br><span class="muted">{vertical["n"]} produits{note}</span></th>'
                        f'<td style="width:55%"><span style="display:flex;border:1px solid var(--line);border-radius:4px;overflow:hidden">{segs}</span></td>'
                        f'<td class="muted">{pcts} %</td></tr>')
        legend = " ".join(f'<span class="sc sc--liste lv-{lvl}"><span class="dot"></span><span class="word">{esc(WORDS_A[lvl] if "A " in rule else WORDS_B[lvl])}</span></span>' for lvl in ORDER)
        legend = f'<span style="display:flex;flex-wrap:wrap;gap:6px 16px">{legend}</span>'
        return f'<p>{legend}</p><table class="matrix">{"".join(rows)}</table>'

    def seen(rule: str) -> str:
        out = []
        for title, gtins in (("Téléviseurs", TV), ("Lave-linge", WM)):
            rows = "".join(
                f'<tr><td style="width:56px">{pic(g, 48)}</td>'
                f'<td><strong>{esc(PRODUCTS[g]["nom"])}</strong><br><span class="muted">{rank_text(info(g))}</span></td>'
                f'<td>{score(info(g, rule), "carte", "A")}</td></tr>' for g in gtins)
            out.append(f"<h4 style='margin:12px 0 4px'>{title}</h4><table class='matrix'>{rows}</table>")
        return "".join(out)

    rule_a = "A propose (8 / 12 / 15)"
    rule_b = "B rang (V2 : 10 / 50 / 90 %)"
    cols = [
        ("Option A : seuils fixes sur /20",
         "Excellent à partir de 15, bon de 12 à 15, moyen de 8 à 12, faible sous 8. Même chiffre, même couleur, dans toutes les catégories.",
         f'<div class="theme"><h3>Répartition par couleur (produits avec offre)</h3>{bars(rule_a)}</div>'
         f'<div class="theme"><h3>Ce que voit l\'acheteur</h3>{seen("A")}</div>'),
        ("Option B : rang dans la catégorie (rang V2)",
         "Top 10 % de la catégorie, moitié haute, moitié basse, 10 % du bas : les seuils déjà utilisés par le verdict V2 de la fiche.",
         f'<div class="theme"><h3>Répartition par couleur (produits avec offre)</h3>{bars(rule_b)}</div>'
         f'<div class="theme"><h3>Ce que voit l\'acheteur</h3>{seen("B")}</div>'),
    ]
    reco = ("<h2>Recommandation : option B, le rang dans la catégorie</h2><ul>"
            "<li>La note /20 est déjà relative à la catégorie (normalisation min-max observée dans la catégorie, "
            "<code>docs/impactscore/v2-design.md</code>) : un 12/20 de téléviseur et un 12/20 de lave-linge ne se comparent pas. Des seuils fixes le laisseraient croire.</li>"
            "<li>Avec A, la couleur dit surtout la catégorie : aucun téléviseur n'est excellent ni faible (63 % bon, 37 % moyen), 72 % des caves à vin sont faibles, 59 % des climatiseurs excellents.</li>"
            "<li>Avec B, chaque catégorie a 10 % de pastilles excellentes et 10 % de faibles : la couleur aide à choisir dans la liste, et elle dit la même chose que la phrase du verdict V2 (« mieux que 70 % des lave-vaisselle »).</li>"
            "<li>Conditions : le niveau calculé aussi pour les catégories encore en méthode V1 (téléviseurs) ; pastille neutre sous 100 produits notés (climatiseurs) ; "
            "le cadre toujours écrit (« dans les lave-linge ») ; une couleur qui peut changer d'un batch à l'autre sans que le produit change.</li></ul>")
    intro = ["Une seule règle de couleur à la place des trois jeux de seuils actuels et du rang V2. "
             "Elle touche au sens de l'ImpactScore : c'est une décision de Goulven.",
             "Aujourd'hui, sur les mêmes 11 264 produits : tiers de 20 → 20 % vert, 74 % pêche, 6 % rouge ; "
             "barre collante 9 et 14 → 13 %, 64 %, 23 % ; verdict V1 8 à 17 → 5 niveaux.", SOURCE]
    return page("Règle de couleur de la note : seuils fixes ou rang dans la catégorie", intro, cols, reco)


# ---------------------------------------------------------------- 03 list card

def card(p: dict, shape: str) -> str:
    return (f'<article style="background:var(--card);border:1px solid var(--line);border-radius:12px;padding:12px;display:flex;flex-direction:column;gap:8px;min-width:0">'
            f'{pic(p["gtin"], 240, fluid=True)}'
            f'<div style="font-size:15px;font-weight:600;line-height:1.3;min-height:2.6em">{esc(p["nom"])}</div>'
            f'<div>{score(p, "carte", shape)}</div>'
            f'<div class="muted">{rank_text(p)}</div>'
            f'<div style="display:flex;align-items:center;gap:8px">{energy(p["classe"], "s")}<span class="muted">Classe énergie</span></div>'
            f'<div>{badges(p)}</div>'
            f'<div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-top:auto"><strong style="font-size:18px">{euros(p["prix"])}</strong>'
            f'<span class="muted">{p["offres"]} offres</span></div>'
            f'<a class="btn" href="#">Voir les offres</a></article>')


def row(p: dict, shape: str) -> str:
    return (f'<div style="display:grid;grid-template-columns:56px 1fr auto;gap:10px;align-items:center;padding:10px 0;border-bottom:1px solid var(--line)">'
            f'{pic(p["gtin"], 56)}'
            f'<div style="min-width:0"><div style="font-weight:600;font-size:14px">{esc(p["nom"])}</div>'
            f'<div style="display:flex;align-items:center;gap:8px;margin-top:4px">{score(p, "liste", shape, word=False)}{energy(p["classe"], "s")}</div></div>'
            f'<strong style="font-size:15px">{euros(p["prix"])}</strong></div>')


def page_cards() -> str:
    def block(shape: str):
        def build():
            grid = "".join(card(info(g), shape) for g in WM)
            grid_tv = "".join(card(info(g), shape) for g in TV)
            rows = "".join(row(info(g), shape) for g in DW)
            return (f'<div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(140px,1fr));gap:10px">{grid}</div>'
                    f'<div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(140px,1fr));gap:10px;margin-top:10px">{grid_tv}</div>'
                    f'<h4 style="margin:16px 0 0;font-size:13px">Rangée de liste (recherche, tableau)</h4>{rows}')
        return build

    cols = [("Variante A : pastille", "Place dans la carte : sous le titre, avant le prix ; l'image reste libre.", themed(block("A"))),
            ("Variante B : jauge segmentée", "Même place ; la jauge suit le chiffre.", themed(block("B")))]
    reco = ("<h2>Recommandation : variante A</h2><p>Dans une carte de 160 px de large (2 colonnes \u00e0 390 px), le chiffre et sa pastille tiennent sur une ligne "
            "et le mot du niveau prend toujours la ligne suivante : hauteur fixe, aucun d\u00e9calage (CLS). Avec la jauge B, chiffre et jauge passent \u00e0 la ligne "
            "d\u00e8s que la note a deux chiffres et une d\u00e9cimale. Ordre de lecture : produit, note, prix, action ; la couleur d'action (#00DE9F, texte fonc\u00e9) "
            "n'appara\u00eet que sur le bouton. Les indices de r\u00e9parabilit\u00e9 et de durabilit\u00e9 ne s'affichent que s'ils sont r\u00e9els (pas les valeurs de cat\u00e9gorie).</p>")
    intro = ["Cartes de liste (catégorie, guides, alternatives) et rangées (recherche, tableau), règle de couleur B. "
             "Lave-linge, téléviseurs (bon, médian, mauvais) et lave-vaisselle en rangées.", SOURCE]
    return page("Carte de liste : place et forme de la note", intro, cols, reco)


# ---------------------------------------------------------------- 04 product header

def header_block(p: dict, shape: str) -> str:
    if p["level"] == "faible":
        sentence = (f"Parmi les 10 % les moins bien classés des {esc(p['items'])} notés. "
                    f'<a href="#" style="color:inherit;text-decoration:underline">Voir des {esc(p["items"])} mieux notés à prix proche</a>')
    else:
        sentence = f"Mieux classé que {p['better']} % des {esc(p['items'])} notés par Nudger."
    return (f'<div style="display:grid;grid-template-columns:minmax(0,120px) 1fr;gap:12px;align-items:start;background:var(--card);border:1px solid var(--line);border-radius:12px;padding:12px;margin-bottom:10px">'
            f'{pic(p["gtin"], 120, fluid=True)}'
            f'<div style="min-width:0"><div class="muted">{esc(p["items"].capitalize())}</div>'
            f'<div style="font-size:20px;font-weight:700;line-height:1.25;margin:2px 0 10px">{esc(p["nom"])}</div>'
            f'<div style="border:2px dashed var(--track);border-radius:10px;padding:10px;display:inline-block;max-width:100%">'
            f'<div class="muted" style="margin-bottom:4px">ImpactScore</div>{score(p, "entete", shape)}'
            f'<div style="font-size:14px;margin-top:6px;white-space:normal">{sentence}</div></div>'
            f'<div style="display:flex;align-items:center;gap:8px;margin-top:10px;flex-wrap:wrap">{energy(p["classe"])}{badges(p)}</div></div></div>')


def page_header() -> str:
    def block(shape: str):
        return lambda: "".join(header_block(info(g), shape) for g in (WM[0], DW[1], TV[2]))

    cols = [("Variante A : pastille", "Seul le bloc en pointillé change ; le reste de l'en-tête est celui de la fiche v3, schématisé.", themed(block("A"))),
            ("Variante B : jauge segmentée", "Même bloc, jauge après le chiffre.", themed(block("B")))]
    reco = ("<h2>Recommandation : variante A</h2><p>Le chiffre en 40 px gras est le titre du bloc ; la pastille de 20 px et le mot disent le niveau ; "
            "la phrase donne le cadre (catégorie, part des produits). Une note faible est montrée telle quelle, avec un lien vers des modèles mieux notés "
            "au lieu d'un avertissement. La flèche énergie garde ses couleurs officielles, avec un contour foncé pour rester visible sur fond clair.</p>")
    intro = ["En-tête de fiche (fiche produit v3, non rouverte : seule la pastille change). Lave-linge LG F14X71WHST, lave-vaisselle ELECTROLUX E62LB200S "
             "(le 13/20 vert dans son verdict et orange dans sa carte d'aujourd'hui), téléviseur SAMSUNG TQ98Q7FAAU (10/20, 1 % du classement).", SOURCE]
    return page("En-tête de fiche : la note comme signature", intro, cols, reco)


# ---------------------------------------------------------------- 05 comparator

def page_compare() -> str:
    def block(shape: str):
        def build():
            ps = [info(g) for g in WM]
            best = max(ps, key=lambda p: p["note"])["gtin"]
            head = "".join(f'<th style="min-width:150px">{pic(p["gtin"], 64)}{esc(p["nom"])}</th>' for p in ps)

            def cell(p, content):
                mark = ' style="outline:2px solid var(--ink);outline-offset:-2px"' if p["gtin"] == best else ""
                return f"<td{mark}>{content}</td>"
            rows = [
                ("ImpactScore", [score(p, "carte", shape) + ("<br><span class='muted'>Meilleur de la sélection</span>" if p["gtin"] == best else "") for p in ps]),
                ("Classement", [rank_text(p) for p in ps]),
                ("Classe énergie", [energy(p["classe"]) for p in ps]),
                ("Réparabilité", [f"{display(p['reparabilite'])}/10" if p.get("reparabilite") is not None else "<span class='muted'>Non communiquée</span>" for p in ps]),
                ("Prix", [f"<strong>{euros(p['prix'])}</strong>" for p in ps]),
                ("", ['<a class="btn" href="#">Voir les offres</a>' for _ in ps]),
            ]
            body = "".join(f"<tr><th>{name}</th>{''.join(cell(p, c) for p, c in zip(ps, cells))}</tr>" for name, cells in rows)
            return f'<div style="overflow-x:auto;background:var(--card);border-radius:12px;padding:8px"><table class="matrix"><tr><th></th>{head}</tr>{body}</table></div>'
        return build

    cols = [("Variante A : pastille", "Ligne ImpactScore en tête du tableau ; la meilleure colonne est marquée par un cadre en encre, pas par une couleur.", themed(block("A"))),
            ("Variante B : jauge segmentée", "Même tableau.", themed(block("B")))]
    reco = ("<h2>Recommandation : variante A</h2><p>Trois colonnes de 150 px tiennent à 390 px avec un défilement horizontal court ; "
            "le mot sous le chiffre permet de comparer sans décoder les couleurs. La meilleure valeur est signalée par un cadre et un texte, "
            "jamais par le vert d'action (#00DE9F) utilisé aujourd'hui.</p>")
    intro = ["Comparateur : trois lave-linge réels (bon, médian, mauvais), règle B. Une valeur absente reste « Non communiquée », jamais zéro.", SOURCE]
    return page("Comparateur : la note sur une ligne", intro, cols, reco)


# ---------------------------------------------------------------- 06 energy classes and badges

def page_grammar() -> str:
    def build():
        arrows = " ".join(energy(letter) for letter in ENERGY)
        p = info(WM[0])
        return (f'<p><strong>Classes énergie</strong> (échelle officielle UE, couleurs inchangées, lettre en encre, contour foncé) :<br>{arrows}</p>'
                f'<p><strong>Note</strong> (rond) : {score(p, "carte", "A")} · {score(info(WM[2]), "carte", "A")}</p>'
                f'<p><strong>Badges</strong> (neutres : contour, encre, pictogramme ; aucune couleur de niveau) :<br>{badges(p)}{chip("Reconditionné", "used")}{chip("Données partielles")}</p>'
                f'<p><strong>Action</strong> (seul usage de #00DE9F, texte foncé) : <a class="btn" href="#">Voir les offres</a></p>')

    rules = ("<ul><li>Rond = note Nudger ; flèche = classe énergie officielle ; pilule à contour = badge ; rectangle plein vert = action. Une forme, un sens.</li>"
             "<li>Les couleurs de niveau (4 + non noté) ne servent qu'à la pastille ou à la jauge de la note : jamais en texte, jamais sur un bouton, un lien ou un badge.</li>"
             "<li>#00DE9F ne sert qu'au fond des actions ; le vert « excellent » (#067A50 clair, #3CCB8C sombre) n'est jamais cliquable.</li>"
             "<li>Classes énergie : couleurs UE inchangées ; le contour foncé de 1 px rend C, D et E visibles sur fond clair (1,1:1 à 1,7:1 sans contour).</li>"
             "<li>Indices de réparabilité et de durabilité : logo officiel inchangé sur la fiche ; badge neutre avec la valeur dans les cartes ; rien si la valeur est absente.</li></ul>")
    cols = [("Grammaire commune", "Forme et rôle de chaque signe.", themed(build)), ("Règles", "", rules)]
    reco = ("<h2>Recommandation</h2><p>Adopter cette grammaire quel que soit le choix A/B de forme et de règle : "
            "elle sépare la note de Nudger (rond), l'étiquette officielle (flèche), les faits (badges neutres) et l'action (bouton vert).</p>")
    intro = ["Classes énergie et badges alignés sur le composant de note ; séparation des couleurs de note et d'action.", SOURCE]
    return page("Classes énergie, badges et action : une grammaire", intro, cols, reco)


PAGES = {
    "01-composant.html": page_component,
    "02-regle-couleur.html": page_rule,
    "03-carte-liste.html": page_cards,
    "04-en-tete-fiche.html": page_header,
    "05-comparateur.html": page_compare,
    "06-energie-badges.html": page_grammar,
}


def main() -> int:
    for name, build in PAGES.items():
        (ROOT / name).write_text(build(), encoding="utf-8")
        print(f"{ROOT / name}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
