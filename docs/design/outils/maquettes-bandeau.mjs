// GOU-3625 : maquettes du modele de bandeau d'en-tete, variantes A (compact neutre) et B (teinte, visuel reserve aux
// categories), sur 3 gabarits : categorie, recherche, article de blog. Donnees : donnees-prod.json (donnees-bandeau.mjs).
// Usage : node docs/design/outils/maquettes-bandeau.mjs docs/design/maquettes/bandeau
// Ecrit <dossier>/{categorie,recherche,article}-{a,b}.html : pages autonomes (CSS inline, police et images locales).
// Propositions seulement : rien n'est applique au site. Couleurs : roles proposes par GOU-3622 (version du 04/12),
// echelles d'espacement, d'arrondi et d'ombre : proposition de GOU-3625 ; echelle typo provisoire (lot B, GOU-3623) ;
// couleur de note provisoire (lot C, GOU-3624).
import fs from 'node:fs'
import path from 'node:path'

const dir = process.argv[2]
const d = JSON.parse(fs.readFileSync(path.join(dir, 'donnees-prod.json'), 'utf8'))
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])
const nf = (n) => new Intl.NumberFormat('fr-FR').format(n)
const eur = (n) => new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'EUR' }).format(n)
const note = (n) => String(n).replace('.', ',')
const niveau = (n) => { const v = +String(n).replace(',', '.'); return v >= 14 ? 'high' : v >= 10 ? 'mid' : 'low' }
const dateFr = (iso) => new Date(iso).toLocaleDateString('fr-FR', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'Europe/Paris' })

const RACINE = '../../../..'
const CSS = `@font-face{font-family:'Hanken Grotesk';src:url('${RACINE}/frontend/app/assets/fonts/HankenGrotesk/HankenGrotesk-Regular.woff2') format('woff2')}
:root{
/* Couleurs : roles proposes par GOU-3622 (clair, 04/12) */
--surface-page:#F4F4F4;--surface-card:#FFFFFF;--surface-header:#FFFFFF;--surface-band:#E6F6F1;--surface-sunken:#EBEEEF;
--text-primary:#004A63;--text-secondary:#3B5A65;--text-tertiary:#576B73;--text-accent:#00785F;--text-link:#006A86;
--action-bg:#00DE9F;--text-on-action:#004A63;--border-subtle:#DDE3E5;--border-control:#7D8F96;--focus-ring:#006A86;
--score-high-bg:#DCFAE6;--score-high-text:#085D3A;--score-mid-bg:#FFEAD5;--score-mid-text:#93370D;--score-low-bg:#FEE4E2;--score-low-text:#912018;
/* Espacements, base 4 px (proposition GOU-3625) */
--space-1:4px;--space-2:8px;--space-3:12px;--space-4:16px;--space-5:24px;--space-6:32px;--space-7:48px;--space-8:64px;
/* Arrondis et ombres (proposition GOU-3625) */
--radius-s:4px;--radius-m:8px;--radius-l:16px;--radius-full:999px;
--shadow-1:0 1px 2px rgba(0,43,56,.08),0 1px 3px rgba(0,43,56,.06);--shadow-2:0 4px 12px rgba(0,43,56,.10)}
*{box-sizing:border-box}body{margin:0;font:16px/1.5 'Hanken Grotesk',system-ui,sans-serif;background:var(--surface-page);color:var(--text-primary)}
a{color:var(--text-link)}a:focus-visible,button:focus-visible{outline:2px solid var(--focus-ring);outline-offset:2px}
.wrap{max-width:1200px;margin:0 auto;padding:0 var(--space-4)}@media(min-width:900px){.wrap{padding:0 var(--space-6)}}
.appbar{background:var(--surface-header);border-bottom:1px solid var(--border-subtle)}
.appbar .wrap{height:56px;display:flex;align-items:center;gap:var(--space-4)}
.brand{display:flex;align-items:center;gap:var(--space-2);font-weight:700;font-size:20px;color:var(--text-primary)}.brand img{height:32px;width:32px;display:block}
.appbar nav{display:none;margin-left:auto;gap:var(--space-5);font-size:15px}.appbar nav a{color:var(--text-primary);text-decoration:none}
.appbar .menu{margin-left:auto;width:40px;height:40px;display:grid;place-items:center;border:0;background:none;color:var(--text-primary)}
@media(min-width:900px){.appbar .wrap{height:64px}.appbar nav{display:flex}.appbar .menu{display:none}}
/* Bandeau d'en-tete : une ancre (fil d'Ariane), un titre, une ligne de meta, une intro de 2 lignes au plus, une action */
.pagehead{padding:var(--space-4) 0}@media(min-width:900px){.pagehead{padding:var(--space-5) 0}}
.pagehead.a{background:var(--surface-card);border-bottom:1px solid var(--border-subtle)}
.pagehead.b{background:var(--surface-band)}
.crumbs{font-size:14px;line-height:20px;color:var(--text-secondary);display:flex;gap:var(--space-2);flex-wrap:wrap;margin:0 0 var(--space-2);padding:0;list-style:none}
.crumbs a{color:var(--text-secondary);text-underline-offset:2px}.crumbs li+li::before{content:'›';margin-right:var(--space-2)}
.crumbs [aria-current]{color:var(--text-primary)}
h1{font-size:28px;line-height:34px;font-weight:700;margin:0;letter-spacing:-.01em}@media(min-width:900px){h1{font-size:40px;line-height:48px}}
.meta{font-size:14px;line-height:20px;color:var(--text-secondary);margin:var(--space-1) 0 0}
.intro{font-size:16px;line-height:24px;color:var(--text-secondary);margin:var(--space-3) 0 0;max-width:72ch;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.lead{font-size:18px;line-height:28px;color:var(--text-secondary);margin:var(--space-3) 0 0;max-width:68ch}
.chips{display:flex;gap:var(--space-2);overflow-x:auto;scrollbar-width:none;margin:var(--space-4) calc(-1 * var(--space-4)) 0;padding:0 var(--space-4)}
@media(min-width:900px){.chips{margin:var(--space-4) 0 0;padding:0;flex-wrap:wrap}}
.chip{flex:none;border:1px solid var(--border-control);border-radius:var(--radius-full);padding:var(--space-2) var(--space-4);font-size:14px;line-height:20px;background:var(--surface-card);color:var(--text-primary);text-decoration:none}
.chip[aria-current]{background:var(--text-primary);color:var(--surface-card);border-color:var(--text-primary)}
.split{display:block}.visual{display:none}
@media(min-width:900px){.split{display:grid;grid-template-columns:1fr 340px;gap:var(--space-7);align-items:center}.visual{display:block}}
.visual .card{grid-template-columns:112px 1fr;box-shadow:var(--shadow-2);border:0}
.visual .card img{width:112px;height:112px}.kicker{font-size:13px;line-height:18px;color:var(--text-secondary);margin:0 0 var(--space-1)}
.searchfield{display:flex;align-items:center;gap:var(--space-2);height:48px;margin-top:var(--space-4);border:1px solid var(--border-control);border-radius:var(--radius-full);background:var(--surface-card);padding:0 var(--space-4);font-size:16px;color:var(--text-primary);max-width:720px}
.searchfield svg{flex:none}.searchfield span{flex:1}.searchfield small{color:var(--text-tertiary);font-size:13px}
.jump{display:inline-flex;align-items:center;gap:var(--space-2);margin-top:var(--space-4);min-height:44px;padding:0 var(--space-4);border:1.5px solid var(--text-accent);border-radius:var(--radius-m);color:var(--text-accent);font-weight:700;text-decoration:none}
/* Contenu sous le bandeau */
main{padding:var(--space-4) 0 var(--space-8)}
.toolbar{display:flex;align-items:center;gap:var(--space-3);flex-wrap:wrap;margin-bottom:var(--space-4);font-size:14px;color:var(--text-secondary)}
.toolbar .count{color:var(--text-primary);font-weight:700}.toolbar .sort{margin-left:auto}
.btn{background:var(--action-bg);color:var(--text-on-action);border:0;border-radius:var(--radius-m);padding:0 var(--space-4);font:inherit;font-weight:700;min-height:44px;display:inline-flex;align-items:center;gap:var(--space-2);text-decoration:none}
.btn.ghost{background:var(--surface-card);border:1px solid var(--border-control);color:var(--text-primary)}
.cards{display:grid;gap:var(--space-3)}@media(min-width:900px){.cards{grid-template-columns:repeat(3,1fr);gap:var(--space-4)}}
.card{background:var(--surface-card);border:1px solid var(--border-subtle);border-radius:var(--radius-l);padding:var(--space-3);display:grid;grid-template-columns:96px 1fr;gap:var(--space-3)}
.card img{width:96px;height:96px;object-fit:contain;background:#fff;border-radius:var(--radius-m)}
.name{font-weight:700;margin:0;font-size:15px;line-height:20px;color:var(--text-primary);overflow-wrap:anywhere}
.sub{font-size:13px;line-height:18px;color:var(--text-secondary);margin:var(--space-1) 0 0}
.row{display:flex;align-items:center;justify-content:space-between;gap:var(--space-2);flex-wrap:wrap;margin-top:var(--space-2)}
.score{display:inline-flex;align-items:baseline;gap:2px;border-radius:var(--radius-m);padding:2px var(--space-2);font-weight:700;font-size:15px}.score small{font-size:12px;font-weight:400}
.high{background:var(--score-high-bg);color:var(--score-high-text)}.mid{background:var(--score-mid-bg);color:var(--score-mid-text)}.low{background:var(--score-low-bg);color:var(--score-low-text)}
.price{font-weight:700;white-space:nowrap}.price small{font-weight:400;color:var(--text-secondary)}
.group{display:flex;justify-content:space-between;align-items:baseline;margin:0 0 var(--space-3)}.group h2{font-size:18px;line-height:24px;margin:0}
.prose{max-width:720px}.prose figure{margin:0 0 var(--space-5)}.prose img{width:100%;height:auto;border-radius:var(--radius-l);display:block}
.prose p{margin:0 0 var(--space-4);line-height:28px;font-size:17px}
.toc{border:1px solid var(--border-subtle);border-radius:var(--radius-m);background:var(--surface-card);padding:var(--space-3) var(--space-4);margin:0 0 var(--space-5);display:flex;justify-content:space-between}
.foot{font-size:13px;color:var(--text-tertiary);border-top:1px solid var(--border-subtle);padding-top:var(--space-4);margin-top:var(--space-7)}`

const LOGO = `${RACINE}/frontend/app/assets/themes/light/logo.svg`
const appbar = () => `<header class="appbar"><div class="wrap"><span class="brand"><img src="${LOGO}" alt="" width="32" height="32">Nudger</span><nav aria-label="Principal"><a href="#">Impact Score</a><a href="#">Les produits</a><a href="#">Blog</a><a href="#">Plus</a></nav><button class="menu" type="button" aria-label="Menu"><svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M3 6h18v2H3zm0 5h18v2H3zm0 5h18v2H3z"/></svg></button></div></header>`
const crumbs = (items) => `<ol class="crumbs" aria-label="Fil d'Ariane">${items.map((it, i) => i === items.length - 1 ? `<li><span aria-current="page">${esc(it)}</span></li>` : `<li><a href="#">${esc(it)}</a></li>`).join('')}</ol>`
const loupe = '<svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true"><circle cx="10" cy="10" r="6.5" fill="none" stroke="currentColor" stroke-width="2"/><path d="M15 15l6 6" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>'
const carte = ({ nom, sous, noteSur20, prixTxt, img }) => `<article class="card"><img src="${esc(img)}" alt="" width="96" height="96"><div><p class="name">${esc(nom)}</p>${sous ? `<p class="sub">${esc(sous)}</p>` : ''}<div class="row"><span class="score ${niveau(noteSur20)}">${note(noteSur20)}<small>/20</small></span><span class="price"><small>dès</small> ${prixTxt}</span></div><div class="row"><a class="btn" href="#">Voir les offres</a></div></div></article>`
const foot = (v, gabarit) => `<p class="foot">Maquette GOU-3625, variante ${v.toUpperCase()} du bandeau d'en-tête, gabarit ${gabarit}. Proposition, non appliquée au site. Données nudger.fr ${esc(d.version)} du ${dateFr(d.date)}. Générée par docs/design/outils/maquettes-bandeau.mjs.</p>`
const page = (titre, corps) => `<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>${esc(titre)}</title><style>${CSS}</style></head><body>${appbar()}${corps}</body></html>\n`

const produits = Object.fromEntries(d.produits.map((p) => [p.gtin, p]))
const tv = [produits['3701542105884'], produits['8806097212324']]

function categorie(v) {
  const c = d.pages.categorie
  const premier = c.premier
  const autres = 9 - c.sousCategories.length
  const tete = `<div>${crumbs(c.filAriane)}<h1>${esc(c.titre)}</h1><p class="meta">${nf(+c.total)} produits notés · neuf et occasion</p><p class="intro">${esc(c.intro)}</p>
<nav class="chips" aria-label="Sous-catégories"><a class="chip" aria-current="page" href="#">Tous</a>${c.sousCategories.map((s) => `<a class="chip" href="#">${esc(s.replace('Téléviseurs ', ''))}</a>`).join('')}<a class="chip" href="#">+${autres} tailles</a></nav></div>`
  const visuel = v === 'b' && premier ? `<aside class="visual" aria-label="En tête du classement"><p class="kicker">En tête du classement Impact Score</p>${carte({ nom: premier.nom, sous: premier.marchand ? `${premier.etat === 'NEUF' ? 'Neuf' : 'Occasion'} chez ${premier.marchand}` : null, noteSur20: premier.note, prixTxt: `${premier.prix} €`, img: premier.vignette })}</aside>` : ''
  const corps = `<section class="pagehead ${v}"><div class="wrap${v === 'b' ? ' split' : ''}">${tete}${visuel}</div></section>
<main><div class="wrap"><div class="toolbar"><a class="btn ghost" href="#">Filtres</a><span class="count">${nf(+c.total)} produits</span><span class="sort">Trier : Impact Score ▾</span></div>
<div class="cards">${tv.map((p) => carte({ nom: p.nom, sous: `${p.offres} offres comparées`, noteSur20: p.note, prixTxt: eur(p.prixMin), img: p.vignette })).join('')}</div>${foot(v, 'catégorie')}</div></main>`
  return page(`Bandeau ${v.toUpperCase()} : catégorie ${c.titre}`, corps)
}

function recherche(v) {
  const r = d.pages.recherche
  const q = new URL('https://x' + r.url).searchParams.get('q')
  const tete = `${crumbs(['Accueil', 'Recherche'])}<h1>Résultats pour « ${esc(q)} »</h1><p class="meta">${r.notes} produits notés trouvés, parmi ${nf(+r.catalogue)} produits évalués</p>
<div class="searchfield" role="search">${loupe}<span>${esc(q)}</span><small>Entrée pour chercher</small></div>`
  const corps = `<section class="pagehead ${v}"><div class="wrap">${tete}</div></section>
<main><div class="wrap"><div class="group"><h2>${esc(r.groupe[0])}</h2><span class="sub">${r.groupe[1]} produits · <a href="#">voir la catégorie</a></span></div>
<div class="cards">${r.resultats.map((p) => carte({ nom: p.nom, sous: `${p.etat === 'NEUF' ? 'Neuf' : 'Occasion'} chez ${p.marchand}`, noteSur20: p.note, prixTxt: `${p.prix} €`, img: p.vignette })).join('')}</div>${foot(v, 'recherche')}</div></main>`
  return page(`Bandeau ${v.toUpperCase()} : recherche ${q}`, corps)
}

function article(v) {
  const a = d.pages.article
  const meta = `<p class="meta">L'équipe Nudger · ${new Date(a.maj).toLocaleDateString('fr-FR', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'Europe/Paris' })} · ${esc(a.lecture.replace(/^Env\. /, '').replace(' de lecture', ''))}</p>`
  const saut = '<a class="jump" href="#produits">Voir les TV les mieux notées <span aria-hidden="true">↓</span></a>'
  const tete = v === 'a'
    ? `${crumbs(a.filAriane.slice(0, 2))}<h1>${esc(a.titre)}</h1>${meta}<p class="lead">${esc(a.chapo)}</p>${saut}`
    : `${crumbs(a.filAriane.slice(0, 2))}<h1>${esc(a.titre)}</h1>${meta}`
  const corps = `<section class="pagehead ${v}"><div class="wrap"><div class="prose">${tete}</div></div></section>
<main><div class="wrap"><div class="prose">${v === 'b' ? `<p class="lead" style="margin-top:0">${esc(a.chapo)}</p>${saut}<div style="height:var(--space-5)"></div>` : ''}
<figure><img src="${esc(a.vignette)}" alt="" width="720" height="384"></figure><div class="toc"><span>Sommaire</span><span aria-hidden="true">▾</span></div>
<p>Choisir une télé, ce n'est pas qu'une affaire de pixels et de prix. C'est aussi une question de taille.</p>${foot(v, 'article')}</div></div></main>`
  return page(`Bandeau ${v.toUpperCase()} : article ${a.titre}`, corps)
}

for (const v of ['a', 'b']) {
  fs.writeFileSync(path.join(dir, `categorie-${v}.html`), categorie(v))
  fs.writeFileSync(path.join(dir, `recherche-${v}.html`), recherche(v))
  fs.writeFileSync(path.join(dir, `article-${v}.html`), article(v))
}
console.error('6 maquettes ecrites dans', dir)
