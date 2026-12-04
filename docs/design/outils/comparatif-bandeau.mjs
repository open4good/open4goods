// GOU-3625 : page de comparaison du bandeau d'en-tete (existant de la prod, variante A, variante B) avec les mesures.
// Usage : node docs/design/outils/comparatif-bandeau.mjs docs/design/maquettes/bandeau
// Lit donnees-prod.json et le dernier mesures/bandeau-*.json, ecrit index.html (captures cote a cote, 390 et 1440 px).
import fs from 'node:fs'
import path from 'node:path'

const dir = process.argv[2]
const d = JSON.parse(fs.readFileSync(path.join(dir, 'donnees-prod.json'), 'utf8'))
const fichier = fs.readdirSync(path.join(dir, 'mesures')).filter((f) => /^bandeau-.*\.json$/.test(f)).sort().pop()
const m = JSON.parse(fs.readFileSync(path.join(dir, 'mesures', fichier), 'utf8')).maquettes
const GABARITS = [['categorie', 'Catégorie', '/televiseurs'], ['recherche', 'Recherche', '/rechercher?q=lave-linge'], ['article', 'Article de blog', d.pages.article.url]]
const px = (v) => (v == null ? 'n/a' : `${new Intl.NumberFormat('fr-FR').format(v)} px`)

const lignes = GABARITS.flatMap(([k, nom]) => [390, 1440].map((w) => {
  const e = d.pages[k].mesures[w]
  const a = m[`${k}-a`][w]; const b = m[`${k}-b`][w]
  const cible = (x) => (k === 'article' ? x.actionVersProduits : x.premierLienOffres)
  const hauteurExistant = k === 'article' ? null : e.bandeau?.hauteur
  return `<tr><td>${nom}</td><td>${w}</td><td>${px(hauteurExistant)}</td><td>${px(a.bandeau.hauteur)}</td><td>${px(b.bandeau.hauteur)}</td><td>${px(e.premierLienMarchand)}</td><td>${px(cible(a))}</td><td>${px(cible(b))}</td><td>${a.echecsContraste.length} / ${b.echecsContraste.length}</td></tr>`
})).join('')

const captures = GABARITS.map(([k, nom, url]) => `<section><h2>${nom} <small>${url}</small></h2>
${[390, 1440].map((w) => `<div class="row w${w}">${[['existant', 'Existant (prod)'], ['a', 'A : compact neutre'], ['b', 'B : teinté']].map(([v, lab]) => {
  const src = v === 'existant' ? `captures/existant-${k}-${w}.png` : `captures/${k}-${v}-${w}.png`
  const lien = v === 'existant' ? '' : ` · <a href="${k}-${v}.html">ouvrir</a>`
  return `<figure><figcaption>${lab}, ${w} px${lien}</figcaption><img src="${src}" alt="${nom}, ${lab}, ${w} px" loading="lazy"></figure>`
}).join('')}</div>`).join('')}</section>`).join('')

const html = `<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>Bandeau d'en-tête : A ou B (GOU-3625)</title>
<style>body{margin:0;font:15px/1.5 system-ui,sans-serif;color:#1d2b33;background:#fff}.doc{max-width:1440px;margin:auto;padding:24px 16px}
h1{font-size:24px;margin:0 0 8px}h2{font-size:18px;margin:32px 0 8px}h2 small{font-weight:400;color:#576B73;font-size:13px}p{max-width:960px;margin:6px 0}
.reco{background:#E6F6F1;border-left:4px solid #00DE9F;padding:12px 16px;border-radius:8px;max-width:960px}
table{border-collapse:collapse;font-size:13px;margin:12px 0}td,th{border:1px solid #ccd5d8;padding:4px 8px;text-align:left}th{background:#F4F4F4}
.row{display:grid;gap:12px;margin:8px 0}.w390{grid-template-columns:repeat(3,minmax(0,300px))}.w1440{grid-template-columns:repeat(3,minmax(0,1fr))}
figure{margin:0}figcaption{font-size:13px;color:#3B5A65;margin-bottom:4px}img{width:100%;border:1px solid #DDE3E5;border-radius:8px;display:block}
@media(max-width:900px){.w390,.w1440{grid-template-columns:1fr}}</style></head><body><div class="doc">
<h1>Bandeau d'en-tête : A (compact neutre) ou B (teinté, visuel réservé aux catégories)</h1>
<p>Un seul modèle pour les pages hors accueil et hors fiche produit : fil d'Ariane, titre aligné à gauche, une ligne de méta, une intro de 2 lignes au plus, une seule action (sous-catégories, champ de recherche, lien vers les produits de l'article). Aucun fond décoratif (image ou SVG). Les deux variantes partagent ce squelette ; elles ne diffèrent que par le fond et le visuel.</p>
<p><b>A</b> : fond blanc et filet, sur toutes les pages. <b>B</b> : aplat menthe (rôle <code>surface.band</code> de GOU-3622) sur toutes les pages, plus, sur ordinateur, un visuel informatif réservé aux catégories et à l'accueil : la carte du produit en tête du classement (masquée sur mobile).</p>
<p class="reco"><b>Recommandation : A.</b> Sur mobile, A et B placent le premier lien vers une offre au même endroit : environ 480 px en catégorie, 390 px en recherche, 400 px pour le lien vers les produits de l'article, contre 1 153, 1 035 et 2 675 px aujourd'hui. Le bandeau lui-même ne raccourcit que sur la recherche (585 à 183 px). En catégorie, il garde à peu près sa hauteur (+7 px sur mobile, +57 px sur ordinateur) : le gain vient de la barre de liste et des blocs retirés entre le bandeau et la liste, qui relèvent des lots catégories et recherche. A n'a aucune image dans le premier écran : l'image de fond est aujourd'hui l'élément LCP de la recherche et du comparateur (GOU-3579). A a aussi le ton sobre de la fiche v3 (« expert, indépendant »). B garde plus de couleur de marque. Sur ordinateur, son visuel de catégorie a un vrai rôle : il met une offre à 227 px au lieu de 522. Ce visuel peut aussi devenir le premier élément de la liste dans A.</p>
<h2>Mesures</h2>
<p>Existant : prod ${d.version}, ${d.date.slice(0, 10)}, même méthode que GOU-3579 (haut du premier lien <code>/contrib/</code>). Maquettes : haut du premier bouton « Voir les offres » ; pour l'article, haut du lien vers les produits (le bloc produits lui-même relève du lot article). Hauteur du bandeau existant mesurée par heuristique (non fiable sur l'article, non donnée). Contraste du bandeau : textes sous le seuil AA (A / B).</p>
<table><thead><tr><th>Gabarit</th><th>Largeur</th><th>Bandeau existant</th><th>Bandeau A</th><th>Bandeau B</th><th>1er lien marchand existant</th><th>A</th><th>B</th><th>Échecs contraste A / B</th></tr></thead><tbody>${lignes}</tbody></table>
<p>Limites : maquettes à 2 produits, barre d'outils de liste simplifiée (filtres, compte, tri sur une ligne) : une part du gain vient de cette barre et de la suppression des blocs entre le bandeau et la liste, qui relèvent des lots catégories et recherche. Graisses simulées par le navigateur (seule la graisse 400 de Hanken Grotesk existe, lot B GOU-3623). Couleur de note provisoire (lot C GOU-3624).</p>
${captures}
<p style="color:#576B73;font-size:13px">Proposition GOU-3625, non appliquée au site. Générée par docs/design/outils/comparatif-bandeau.mjs à partir de ${fichier}.</p>
</div></body></html>
`
fs.writeFileSync(path.join(dir, 'index.html'), html)
console.error('index.html ecrit')
