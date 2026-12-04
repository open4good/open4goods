#!/usr/bin/env python3
"""Maquettes HTML de la typographie, phase 3 DA (GOU-3623).

Écrit dans docs/design/maquettes/typographie/ :
- specimen-echelle.html : l'échelle proposée (fluide et paliers), les graisses simulées et réelles,
  le tableau des contrastes des couleurs de texte employées ;
- categorie-<variante>.html et article-<variante>.html : la page catégorie TV et l'article
  « Quelle taille de TV » dans chaque variante (0 actuel, A Hanken seule, B Source Serif 4,
  C Bricolage Grotesque) ;
- comparatif-categorie.html et comparatif-article.html : les variantes côte à côte à 390 px.
Données : produits de nudger.fr lus dans products-moustik (prod) le 04/12/2026, textes de la
catégorie et de l'article tels qu'en prod. CSS inline, polices locales (polices/), aucun réseau.

Usage : python3 -I docs/design/outils/maquettes-typo.py [racine du dépôt]
"""

import html
import sys
from pathlib import Path

DOSSIER = "docs/design/maquettes/typographie"

# (nom, marque, ImpactScore /20, classe énergie, prix min €, marchand, offres) au 04/12/2026.
TV_HAUT = [
    ("NEVIR NVR-8430-32WBT", "Nevir", 14.93, "E", 172.21, "cdiscount.com", 2),
    ("NEVIR NVR-8840-40FHWBT", "Nevir", 14.73, "E", 231.52, "cdiscount.com", 2),
    ("CONTINENTAL EDISON CELED32HD26B7", "Continental Edison", 14.48, "D", 99.99, "cdiscount.com", 4),
    ("PHILIPS 32PFS6908/12", "Philips", 14.23, "F", 475.95, "cdiscount.com", 6),
]
TV_MILIEU = [("PHILIPS 85PQS9001/12", "Philips", 11.38, None, 1490.00, "fnac.com", 4)]
TV_BAS = [
    ("TCL 115X955 MAXX7", "TCL", 8.84, "G", 8999.00, "fnac.com", 2),
    ("LG OLED88Z29LA", "LG", 8.63, "G", 13999.99, "cdiscount.com", 2),
]
AUTRES = [  # spécimen : lave-linge et lave-vaisselle, un bon et un mauvais score
    ("ASKO W7096XG", "lave-linge", 17.32, "A", 1702.99, "darty.com", 3),
    ("LG F761TOWERB2", "lave-linge", 5.71, "E", 1780.99, "darty.com", 9),
    ("ELECTROLUX E82LX520T", "lave-vaisselle", 16.80, "A", 998.00, "Carrefour marketplace", 5),
    ("ELECTROLUX EEA12100L", "lave-vaisselle", 3.28, "F", 551.00, "manomano.fr", 3),
]

# Échelle proposée : (niveau, classe, px mobile 390, px bureau 1440, interlignage, graisse, approche,
# classe Vuetify 4 cible, anciennes classes v3 du code à migrer).
ECHELLE = [
    ("Display", "t-display", 32, 52, 1.1, 700, -0.02, "text-display-medium", "—"),
    ("Titre 1", "t-h1", 28, 40, 1.2, 700, -0.015, "text-headline-large", "text-h3"),
    ("Titre 2", "t-h2", 22, 28, 1.25, 700, -0.01, "text-headline-small", "text-h4"),
    ("Titre 3", "t-h3", 18, 20, 1.35, 600, 0, "text-title-large", "text-h5, text-h6, text-subtitle-1"),
    ("Corps", "t-corps", 16, 16, 1.5, 400, 0, "text-body-large", "text-body-1"),
    ("Petit", "t-petit", 14, 14, 1.45, 400, 0, "text-body-medium (600 : text-label-large)", "text-body-2, text-subtitle-2, text-button"),
    ("Légende", "t-legende", 12, 12, 1.35, 400, 0.01, "text-body-small", "text-caption, text-overline"),
]

VARIANTES = {
    "0-actuel": ("Actuel : Regular 400 seul, gras simulés", "HG-actuel", None),
    "a-hanken": ("A : Hanken Grotesk seule, vraies graisses 400/600/700", "Hanken Grotesk", None),
    "b-source-serif": ("B : titres en Source Serif 4 600, texte en Hanken Grotesk", "Hanken Grotesk", "Source Serif 4 titre"),
    "c-bricolage": ("C : titres en Bricolage Grotesque 700, texte en Hanken Grotesk", "Hanken Grotesk", "Bricolage Grotesque titre"),
}

COULEURS = {  # couleurs provisoires des maquettes (le lot A les fixe), toutes mesurées ci-dessous
    "texte": "#101828", "secondaire": "#475467", "lien": "#006B80", "fond": "#FFFFFF",
    "fond-doux": "#F4F6F8", "action": "#00DE9F", "texte-action": "#0B2A1F",
    "bandeau-debut": "#00A1C2", "bandeau-fin": "#00DE9F", "texte-bandeau": "#062A33",
}
PAIRES = [  # (texte, fond, usage, seuil)
    ("texte", "fond", "titres et corps", 4.5), ("secondaire", "fond", "petit, légende", 4.5),
    ("secondaire", "fond-doux", "légende sur carte", 4.5), ("lien", "fond", "liens", 4.5),
    ("texte-action", "action", "bouton « Voir l'offre »", 4.5),
    ("texte-bandeau", "bandeau-debut", "titre et intro du bandeau (début du dégradé)", 4.5),
    ("texte-bandeau", "bandeau-fin", "titre et intro du bandeau (fin du dégradé)", 4.5),
    ("texte", "fond-doux", "texte sur carte", 4.5),
]


def luminance(hexa):
    r, g, b = (int(hexa[i:i + 2], 16) / 255 for i in (1, 3, 5))
    lin = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in (r, g, b)]
    return 0.2126 * lin[0] + 0.7152 * lin[1] + 0.0722 * lin[2]


def contraste(a, b):
    """Rapport de contraste WCAG 2.x."""
    la, lb = sorted((luminance(a), luminance(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)


def clamp(mobile, bureau):
    """clamp() linéaire entre 390 et 1440 px de large."""
    if mobile == bureau:
        return f"{mobile / 16:g}rem"
    pente = (bureau - mobile) / (1440 - 390)
    base = mobile - 390 * pente
    return f"clamp({mobile / 16:g}rem, {base / 16:.4f}rem + {pente * 100:.4f}vw, {bureau / 16:g}rem)"


def euros(v):
    entier, dec = f"{v:,.2f}".split(".")
    return entier.replace(",", " ") + "," + dec + " €"


def note(v):
    return f"{v:.1f}".replace(".", ",")


POLICES = """
@font-face{font-family:"HG-actuel";font-weight:400;font-style:normal;src:url(polices/HankenGrotesk-Regular.woff2) format("woff2")}
@font-face{font-family:"Hanken Grotesk";font-weight:400 800;font-style:normal;src:url(polices/HankenGrotesk-var-400-800.woff2) format("woff2")}
@font-face{font-family:"Hanken Grotesk";font-weight:400 700;font-style:italic;src:url(polices/HankenGrotesk-Italic-var-400-700.woff2) format("woff2")}
@font-face{font-family:"Source Serif 4 titre";font-weight:600;src:url(polices/SourceSerif4-titre-600.woff2) format("woff2")}
@font-face{font-family:"Bricolage Grotesque titre";font-weight:700;src:url(polices/BricolageGrotesque-titre-700.woff2) format("woff2")}
"""


def css(texte, titre, paliers=False):
    c = COULEURS
    regles = []
    for _, classe, m, b, li, g, tr, _, _ in ECHELLE:
        taille = f"{m / 16:g}rem" if paliers else clamp(m, b)
        regles.append(f".{classe}{{font-size:{taille};line-height:{li};font-weight:{g};letter-spacing:{tr}em}}")
        if paliers and m != b:
            regles.append(f"@media(min-width:960px){{.{classe}{{font-size:{b / 16:g}rem}}}}")
    famille_titre = f'"{titre}","{texte}",sans-serif' if titre else f'"{texte}",sans-serif'
    return POLICES + "\n".join(regles) + f"""
*{{box-sizing:border-box}}
body{{margin:0;font-family:"{texte}",sans-serif;color:{c['texte']};background:{c['fond']};font-size:1rem;line-height:1.5}}
.t-display,.t-h1,.t-h2{{font-family:{famille_titre};margin:0}}
.t-h3{{margin:0}}
.f600{{font-weight:600}} .f700{{font-weight:700}}
.sec{{color:{c['secondaire']}}}
a{{color:{c['lien']}}}
.page{{max-width:1200px;margin:0 auto;padding:0 16px}}
.bandeau-maquette{{background:#111;color:#fff;font:12px/1.4 sans-serif;padding:6px 16px}}
.entete{{display:flex;align-items:center;gap:12px;padding:12px 16px;border-bottom:1px solid #E4E7EC}}
.marque{{font-weight:700;font-size:1.25rem;letter-spacing:-0.01em}} .marque span{{color:{c['bandeau-debut']}}}
.ariane{{padding:12px 0 4px}}
.bandeau{{background:linear-gradient(120deg,{c['bandeau-debut']},{c['bandeau-fin']});color:{c['texte-bandeau']};padding:24px 16px;border-radius:16px;margin:8px 0 24px}}
.bandeau p{{margin:8px 0 0;max-width:62ch}}
.grille{{display:grid;grid-template-columns:1fr;gap:12px;margin:12px 0 32px}}
@media(min-width:720px){{.grille{{grid-template-columns:repeat(2,1fr)}}}}
@media(min-width:1100px){{.grille{{grid-template-columns:repeat(4,1fr)}}}}
.carte{{background:{c['fond-doux']};border-radius:12px;padding:16px;display:flex;flex-direction:column;gap:6px}}
.ligne{{display:flex;flex-wrap:wrap;align-items:baseline;justify-content:space-between;gap:4px 8px}}
.note{{font-variant-numeric:tabular-nums lining-nums}}
.prix{{font-variant-numeric:tabular-nums lining-nums;white-space:nowrap}}
.energie{{display:inline-block;border:1px solid {c['secondaire']};border-radius:4px;padding:0 6px}}
.bouton{{display:block;text-align:center;background:{c['action']};color:{c['texte-action']};border-radius:8px;padding:10px 12px;text-decoration:none;margin-top:6px}}
.article{{max-width:720px}}
.article p,.article li{{max-width:68ch}}
.article h2{{margin:32px 0 8px}}
table{{border-collapse:collapse;width:100%;margin:12px 0}} th,td{{text-align:left;padding:6px 8px;border-bottom:1px solid #E4E7EC}}
th{{font-weight:600}}
.specimen td{{vertical-align:baseline}}
"""


def entete(libelle):
    return (f'<div class="bandeau-maquette">Maquette GOU-3623 · {html.escape(libelle)} · données de prod du 04/12/2026</div>'
            '<header class="entete"><span class="marque">nud<span>ger</span></span>'
            '<span class="t-petit sec">logo réel non reproduit dans la maquette</span></header>')


def carte(p):
    nom, marque, score, energie, prix, marchand, offres = p
    classe = f'<span class="t-petit f600 energie">Classe {energie}</span>' if energie else '<span class="t-petit sec">Classe énergie non renseignée</span>'
    return f"""<article class="carte">
<h3 class="t-h3">{html.escape(nom)}</h3>
<span class="t-petit sec">{html.escape(marque)}</span>
<div class="ligne"><span><span class="t-h2 note" style="font-family:inherit">{note(score)}</span><span class="t-petit sec">/20</span></span>{classe}</div>
<span class="t-legende sec">Impact Score</span>
<div class="ligne"><span class="t-h3 f700 prix">{euros(prix)}</span><span class="t-legende sec">chez {html.escape(marchand)} · {offres} offres</span></div>
<a class="bouton t-petit f600" href="#">Voir l'offre</a>
</article>"""


def categorie(variante):
    libelle, texte, titre = VARIANTES[variante]
    corps = f"""{entete(libelle)}<main class="page">
<nav class="ariane t-legende sec">Accueil › Catégories › Téléviseurs</nav>
<section class="bandeau"><h1 class="t-h1">Téléviseurs</h1>
<p class="t-corps">Bienvenue dans notre rubrique téléviseurs. Devenus des objets quasi nécessaires, nos téléviseurs ne sont malheureusement pas neutres pour l'environnement. Heureusement, Nudger est là pour vous informer et vous aider à comparer les téléviseurs : le mieux classé à l'Impact Score parmi ceux qui répondent à votre besoin.</p>
<p class="t-petit f600">1&#8239;216 téléviseurs notés, avec au moins deux offres</p></section>
<h2 class="t-h2">Les mieux notés à l'Impact Score</h2>
<div class="grille">{''.join(carte(p) for p in TV_HAUT)}</div>
<h2 class="t-h2">Les moins bien notés</h2>
<p class="t-corps sec">Le score est montré même quand il est mauvais : ces modèles consomment le plus et durent le moins.</p>
<div class="grille">{''.join(carte(p) for p in TV_MILIEU + TV_BAS)}</div>
</main>"""
    return document(f"Catégorie TV · {libelle}", css(texte, titre), corps)


def article(variante):
    libelle, texte, titre = VARIANTES[variante]
    corps = f"""{entete(libelle)}<main class="page article">
<nav class="ariane t-legende sec">Accueil › Blog › TV</nav>
<h1 class="t-h1">Quelle taille de TV choisir selon la distance de recul ?</h1>
<p class="t-legende sec">Par l'équipe Nudger · publié le 01/08/2025, mis à jour le 28/11/2026</p>
<p class="t-corps">Choisir une télé, ce n'est pas qu'une affaire de pixels et de prix. C'est aussi une question de <strong>taille</strong>. Et quand on parle de taille d'écran, les doutes commencent : <em>est-ce qu'un 55 pouces, ce n'est pas trop grand ? Est-ce qu'un 43 pouces, ce n'est pas trop petit ?</em> Nudger vous explique tout, avec des <strong>repères clairs</strong> pour ne plus se tromper.</p>
<h2 class="t-h2">Quelles sont les dimensions (largeur x hauteur) d'une TV 55 pouces ?</h2>
<p class="t-corps">Une TV 55 pouces a une diagonale de 140 cm, pour un écran d'environ 122 cm de large et 69 cm de haut. Le tableau ci-dessous donne les dimensions de la dalle pour les tailles courantes (format 16:9).</p>
<table class="t-petit"><thead><tr><th>Taille (pouces)</th><th>Diagonale (cm)</th><th>Largeur (cm)</th><th>Hauteur (cm)</th></tr></thead><tbody>
<tr><td>43</td><td>109</td><td>95</td><td>53</td></tr><tr><td>55</td><td>140</td><td>122</td><td>69</td></tr><tr><td>65</td><td>165</td><td>144</td><td>81</td></tr><tr><td>75</td><td>190</td><td>166</td><td>93</td></tr></tbody></table>
<h3 class="t-h3">Téléviseurs les mieux notés par l'Impact Score, avec une offre en ligne</h3>
<div class="grille" style="grid-template-columns:repeat(auto-fill,minmax(210px,1fr))">{''.join(carte(p) for p in TV_HAUT[:3])}</div>
<h2 class="t-h2">Quelle taille de TV pour 2, 3 ou 4 m de recul ?</h2>
<p class="t-corps">La question à vous poser n'est pas « Quelle taille me plaît ? », mais plutôt : <strong>« À quelle distance vais-je regarder ma TV ? »</strong> La <strong>distance de recul</strong> est l'espace entre votre canapé et votre téléviseur. Elle détermine <strong>le confort visuel</strong> : trop près, l'image devient pixelisée et fatigante ; trop loin, vous perdez les détails.</p>
<p class="t-corps">Si votre canapé est à <strong>2 mètres</strong> du mur, une télé entre <strong>50 et 65 pouces</strong> est idéale. Parcourez toutes les <a href="#">télévisions comparées par Nudger</a> et leur Impact Score.</p>
</main>"""
    return document(f"Article · {libelle}", css(texte, titre), corps)


def specimen():
    lignes = []
    for nom, classe, m, b, li, g, tr, vuetify, ancien in ECHELLE:
        lignes.append(f"""<tr><td class="t-petit f600">{nom}</td>
<td><span class="{classe}" style="margin:0">Quelle taille de TV choisir ?</span></td>
<td class="t-petit">{m} / {round(m * li)} px</td><td class="t-petit">{b} / {round(b * li)} px</td><td class="t-petit">{g}</td>
<td class="t-legende"><code>{clamp(m, b)}</code></td><td class="t-legende">{vuetify}<br><span class="sec">remplace {ancien}</span></td></tr>""")
    graisses = "".join(
        f'<tr><td class="t-petit f600">{g}</td><td style="font-family:HG-actuel;font-weight:{g};font-size:1.5rem">Philips 32PFS6908 · 14,2/20 · 475,95 €</td>'
        f'<td style="font-family:\'Hanken Grotesk\';font-weight:{g};font-size:1.5rem">Philips 32PFS6908 · 14,2/20 · 475,95 €</td></tr>'
        for g in (400, 500, 600, 700, 800))
    titres = "".join(
        f'<tr><td class="t-petit f600">{lib}</td><td style="font-family:{fam};font-size:2rem;line-height:1.2;font-weight:{g}">Le score, même quand il est mauvais</td></tr>'
        for lib, fam, g in (("A · Hanken Grotesk 700", "'Hanken Grotesk'", 700), ("B · Source Serif 4 600", "'Source Serif 4 titre'", 600),
                            ("C · Bricolage Grotesque 700", "'Bricolage Grotesque titre'", 700)))
    produits = "".join(f"<li class='t-corps'>{html.escape(n)} ({cat}) : <strong class='note'>{note(s)}/20</strong>, classe {e}, {euros(p)} chez {html.escape(m)}</li>"
                       for n, cat, s, e, p, m, _ in AUTRES)
    contrastes = "".join(
        f"<tr><td><span style='color:{COULEURS[t]};background:{COULEURS[f]};padding:2px 6px'>{COULEURS[t]} sur {COULEURS[f]}</span></td>"
        f"<td>{u}</td><td class='f600'>{contraste(COULEURS[t], COULEURS[f]):.2f}:1</td><td>{'conforme' if contraste(COULEURS[t], COULEURS[f]) >= s else 'ÉCHEC'} (seuil {s}:1)</td></tr>"
        for t, f, u, s in PAIRES)
    corps = f"""{entete('spécimen de l échelle typographique')}<main class="page">
<h1 class="t-h1" style="margin-top:16px">Échelle typographique proposée (7 niveaux)</h1>
<p class="t-corps sec">Tailles à 390 px puis à 1440 px (taille / interligne). Entre les deux, variante fluide : <code>clamp()</code> ci-dessous ; variante à paliers : la valeur mobile sous 960 px, la valeur bureau au-dessus. Redimensionnez la fenêtre pour voir la variante fluide.</p>
<div style="overflow-x:auto"><table class="specimen"><thead><tr><th>Niveau</th><th>Exemple</th><th>Mobile</th><th>Bureau</th><th>Graisse</th><th>Fluide</th><th>Vuetify 4</th></tr></thead><tbody>{''.join(lignes)}</tbody></table></div>
<h2 class="t-h2">Graisses : simulées (actuel) et réelles</h2>
<p class="t-corps sec">Colonne de gauche : seul le Regular est chargé, le navigateur épaissit le dessin (prod actuelle). Colonne de droite : Hanken Grotesk variable, vraies graisses. 500 et 800 sont montrés pour l'inventaire ; la proposition n'en garde que 400, 600 et 700.</p>
<div style="overflow-x:auto"><table><thead><tr><th>Graisse</th><th>Actuel (simulé)</th><th>Proposé (réel)</th></tr></thead><tbody>{graisses}</tbody></table></div>
<h2 class="t-h2">Police de titre : les trois variantes</h2>
<table><tbody>{titres}</tbody></table>
<h2 class="t-h2">Autres produits de prod (bon et mauvais score)</h2><ul>{produits}</ul>
<h2 class="t-h2">Contrastes des couleurs de texte des maquettes (WCAG 2.x, calculés par ce script)</h2>
<p class="t-petit sec">Couleurs provisoires : le rôle des couleurs relève du lot A (GOU-3622).</p>
<table class="t-petit"><thead><tr><th>Paire</th><th>Usage</th><th>Rapport</th><th>AA</th></tr></thead><tbody>{contrastes}</tbody></table>
</main>"""
    return document("Spécimen de l'échelle typographique", css("Hanken Grotesk", None), corps)


def comparatif(page):
    cadres = "".join(
        f'<figure style="margin:0"><figcaption style="font:600 13px/1.3 sans-serif;margin-bottom:6px;max-width:390px">{html.escape(lib)}</figcaption>'
        f'<iframe src="{page}-{v}.html" title="{html.escape(lib)}" style="width:390px;height:1500px;border:1px solid #ccc"></iframe></figure>'
        for v, (lib, _, _) in VARIANTES.items())
    return document(f"Comparatif {page}", "body{margin:0;padding:12px;font-family:sans-serif}",
                    f'<p style="font:14px sans-serif">GOU-3623 · {page} à 390 px, variantes côte à côte. Ouvrez chaque fichier seul pour la vue 1440 px.</p>'
                    f'<div style="display:flex;gap:16px;align-items:flex-start">{cadres}</div>')


def document(titre, style, corps):
    return (f'<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
            f'<meta name="robots" content="noindex"><title>{html.escape(titre)}</title><style>{style}</style></head><body>{corps}</body></html>\n')


def main():
    sortie = Path(sys.argv[1] if len(sys.argv) > 1 else ".") / DOSSIER
    sortie.mkdir(parents=True, exist_ok=True)
    fichiers = {"specimen-echelle.html": specimen(), "comparatif-categorie.html": comparatif("categorie"),
                "comparatif-article.html": comparatif("article")}
    for v in VARIANTES:
        fichiers[f"categorie-{v}.html"] = categorie(v)
        fichiers[f"article-{v}.html"] = article(v)
    for nom, contenu in fichiers.items():
        (sortie / nom).write_text(contenu, encoding="utf-8")
    for t, f, u, s in PAIRES:
        r = contraste(COULEURS[t], COULEURS[f])
        print(f"{COULEURS[t]} sur {COULEURS[f]} ({u}) : {r:.2f}:1 {'conforme' if r >= s else 'ÉCHEC'}")
    for _, _, m, b, *_ in ECHELLE:
        print(m, b, clamp(m, b))


if __name__ == "__main__":
    main()
