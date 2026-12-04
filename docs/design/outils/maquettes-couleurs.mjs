// GOU-3622 : genere les maquettes HTML autonomes de docs/design/maquettes/couleurs/ depuis couleurs-roles.json
// et donnees-prod.json (CSS inline, logos embarques, vignettes locales, police Hanken Grotesk du depot).
// Usage : node maquettes-couleurs.mjs   (sans dependance ni reseau)
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadRoles, matrice, ratio } from './contraste-roles.mjs'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '../../..')
const out = path.resolve(here, '../maquettes/couleurs')
const roles = loadRoles()
const prod = JSON.parse(fs.readFileSync(path.join(out, 'donnees-prod.json'), 'utf8'))
const THEMES = { clair: 'Clair', 'sombre-a': 'Sombre A : gris-bleu pétrole', 'sombre-b': 'Sombre B : vert-cyan profond' }
const fr = (n, d = 2) => n.toLocaleString('fr-FR', { minimumFractionDigits: d, maximumFractionDigits: d })
const esc = (s) => String(s ?? '').replace(/&/g, '&amp;').replace(/</g, '&lt;')

// Logos du depot, embarques en data URI ; « logo-sombre-propose » = forme de logo.svg + degrade de marque de logo-inversed.svg.
const svg = (p) => fs.readFileSync(path.join(root, 'frontend/app/assets/themes', p), 'utf8')
const logoSombre = svg('light/logo.svg').replace(/<linearGradient[\s\S]*?<\/linearGradient>/, '<linearGradient id="g" x1="5.75" y1="5.75" x2="368.96" y2="368.96" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#00de9f"/><stop offset="1" stop-color="#00a1c2"/></linearGradient>').replace(/url\(#[^)]*\)/, 'url(#g)')
const LOGOS = {
  'light/logo.svg (actuel, clair)': svg('light/logo.svg'),
  'light/logo-inversed.svg (miroir)': svg('light/logo-inversed.svg'),
  'dark/logo.svg (actuel, sombre)': svg('dark/logo.svg'),
  'dark/picto logo variante -sombre.svg': svg('dark/picto logo variante -sombre.svg'),
  'proposé : forme actuelle, dégradé #00DE9F vers #00A1C2': logoSombre,
}
const uri = (s) => 'data:image/svg+xml;base64,' + Buffer.from(s).toString('base64')
const stops = (s) => [...s.matchAll(/stop-color="(#[0-9a-fA-F]{6})"/g)].map((m) => m[1].toUpperCase())
const logoFor = (theme) => uri(theme === 'clair' ? LOGOS['light/logo.svg (actuel, clair)'] : logoSombre)

const vars = Object.entries(roles.themes).map(([k, t]) => `.t-${k}{${Object.entries(t).map(([n, v]) => `--${n.replace(/\./g, '-')}:${v}`).join(';')}}`).join('\n')
const CSS = `@font-face{font-family:'Hanken Grotesk';src:url('../../../../frontend/app/assets/fonts/HankenGrotesk/HankenGrotesk-Regular.woff2') format('woff2')}
*{box-sizing:border-box}body{margin:0;font:16px/1.5 'Hanken Grotesk',system-ui,sans-serif;background:#fff;color:#1d2b33}
${vars}
.doc{padding:24px 16px;max-width:1440px;margin:auto}.doc h1{font-size:24px;margin:0 0 8px}.doc p{margin:4px 0;max-width:900px}
.grid{display:grid;gap:16px;padding:0 16px 32px;max-width:1440px;margin:auto}@media(min-width:900px){.grid.c2{grid-template-columns:1fr 1fr}.grid.c3{grid-template-columns:repeat(3,1fr)}}
.col>h2{font-size:15px;margin:0 0 8px;color:#1d2b33}.reco{background:#00DE9F;color:#004A63;border-radius:4px;padding:0 6px;font-size:13px;margin-left:6px}
.theme{background:var(--surface-page);color:var(--text-primary);border-radius:12px;padding:16px;margin-bottom:16px;border:1px solid var(--border-subtle)}
.theme>.lab{font-size:13px;color:var(--text-secondary);margin:0 0 12px}
.card{background:var(--surface-card);border:1px solid var(--border-subtle);border-radius:12px;padding:12px;display:grid;grid-template-columns:96px 1fr;gap:12px;margin-bottom:12px}
.card img{width:96px;height:96px;object-fit:contain;background:#fff;border-radius:8px}
.name{font-weight:700;margin:0;font-size:16px;color:var(--text-primary)}.meta{font-size:14px;color:var(--text-secondary);margin:2px 0}.mute{font-size:13px;color:var(--text-tertiary)}
.acc{color:var(--text-accent);font-size:14px;font-weight:700}a{color:var(--text-link);text-decoration:underline}a.v{color:var(--text-link-visited)}
.score{display:inline-flex;align-items:baseline;gap:2px;border-radius:8px;padding:2px 8px;font-weight:700;font-size:15px}.score small{font-size:12px;font-weight:400}
.high{background:var(--score-high-bg);color:var(--score-high-text)}.mid{background:var(--score-mid-bg);color:var(--score-mid-text)}.low{background:var(--score-low-bg);color:var(--score-low-text)}
.row{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-top:8px}
.btn{background:var(--action-bg);color:var(--text-on-action);border:0;border-radius:8px;padding:10px 16px;font:inherit;font-weight:700;min-height:44px}
.btn2{background:transparent;color:var(--action-secondary);border:1.5px solid var(--action-secondary);border-radius:8px;padding:9px 14px;font:inherit;font-weight:700;min-height:44px}
.focus{outline:2px solid var(--focus-ring);outline-offset:2px}
.band{border-radius:12px;padding:20px 16px;margin-bottom:12px}.band h3{font-size:28px;line-height:1.15;margin:0 0 8px}.band p{margin:0 0 12px;font-size:15px}
.grad{background:linear-gradient(120deg,var(--gradient-start),var(--gradient-end));color:var(--text-on-gradient)}
.flat{background:var(--surface-band);color:var(--text-primary);border-left:4px solid var(--action-bg)}.flat p{color:var(--text-secondary)}
.chips{display:flex;gap:8px;flex-wrap:wrap}.chip{border-radius:999px;padding:6px 12px;font-size:14px;min-height:32px;background:var(--surface-card);color:var(--text-primary);border:1px solid var(--border-control)}
.grad .chip{background:rgba(255,255,255,.92);color:#004A63;border-color:transparent}.t-sombre-a .grad .chip,.t-sombre-b .grad .chip{background:var(--surface-card);color:var(--text-primary)}
.hdr{background:var(--surface-header);border-bottom:1px solid var(--border-subtle);display:flex;align-items:center;gap:12px;padding:8px 12px;border-radius:12px 12px 0 0}
.logo{display:flex;align-items:center;gap:8px;font-weight:700;font-size:20px;color:var(--text-primary)}.logo img{width:40px;height:40px}
.search{flex:1;display:none;background:var(--surface-sunken);border:1px solid var(--border-control);border-radius:999px;padding:8px 14px;color:var(--text-tertiary)}@media(min-width:900px){.search{display:block}.ico.s{display:none}}
.ico{margin-left:auto;width:40px;height:40px;border-radius:999px;border:1px solid var(--border-control);display:grid;place-items:center;color:var(--text-primary)}.ico+.ico{margin-left:0}
.bar{background:var(--surface-raised);border-top:1px solid var(--border-subtle);display:flex;align-items:center;justify-content:space-between;padding:10px 12px;border-radius:0 0 12px 12px;box-shadow:0 -4px 12px rgba(0,0,0,.12)}
.phone{max-width:390px;border:1px solid var(--border-subtle);border-radius:14px;overflow:hidden;background:var(--surface-page)}
.state{border-radius:10px;padding:12px 14px;margin-bottom:10px;display:flex;gap:10px;border-left:4px solid currentColor}.state b{display:block}
.success{background:var(--state-success-bg);color:var(--state-success-text)}.warning{background:var(--state-warning-bg);color:var(--state-warning-text)}.error{background:var(--state-error-bg);color:var(--state-error-text)}.info{background:var(--state-info-bg);color:var(--state-info-text)}
table{border-collapse:collapse;font-size:13px;width:100%}td,th{border:1px solid #ccd5d8;padding:4px 6px;text-align:left}.sw{display:inline-block;width:14px;height:14px;border-radius:3px;border:1px solid #999;vertical-align:middle;margin-right:4px}`

const page = (file, title, intro, body) => fs.writeFileSync(path.join(out, file), `<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>${esc(title)}</title><style>${CSS}</style></head><body><div class="doc"><h1>${esc(title)}</h1>${intro.map((p) => `<p>${p}</p>`).join('')}<p class="mute" style="color:#576B73">Proposition GOU-3622, non appliquée au site. Données de prod nudger.fr ${esc(prod.version)} du ${prod.date.slice(0, 10)}. Généré par docs/design/outils/maquettes-couleurs.mjs.</p></div>${body}</body></html>\n`)

const tone = (n) => (n >= 14 ? 'high' : n >= 10 ? 'mid' : 'low') // seuils provisoires : la regle de la note est le lot C (GOU-3624)
const carte = (p) => `<article class="card"><img src="${p.vignette}" alt="" width="96" height="96"><div><p class="name">${esc(p.nom)}</p><p class="meta">${esc(p.categorie)}</p>
<div class="row"><span class="score ${tone(p.note)}">${fr(p.note, 1)}<small>/20</small></span><span class="acc">${p.offres} offre${p.offres > 1 ? 's' : ''} comparée${p.offres > 1 ? 's' : ''}</span></div>
<div class="row"><span><span class="mute">dès</span> <b>${fr(+p.prixMin)} &euro;</b></span><button class="btn" type="button">Voir les offres</button></div></div></article>`
const themed = (theme, inner, extra = '') => `<div class="theme t-${theme}"${extra}><p class="lab">${THEMES[theme]}</p>${inner}</div>`
const reco = (s) => `${s}<span class="reco">recommandé</span>`
const [tvBon, tvMauvais, llBon, llMauvais, lvBon, lvClic] = prod.produits
const cat = prod.categorie

// 1. Carte produit de liste
page('carte-produit.html', 'Carte produit de liste : clair, sombre A, sombre B', ['Mêmes produits dans les trois thèmes : un bon et un mauvais score par catégorie. Pastille de note aux teintes de la fiche v3 (seuils provisoires 14 et 10 : décision du lot C, GOU-3624).'],
  `<div class="grid c3">${Object.keys(THEMES).map((t) => `<div class="col"><h2>${t === 'sombre-a' ? reco(THEMES[t]) : THEMES[t]}</h2>${themed(t, prod.produits.map(carte).join(''))}</div>`).join('')}</div>`)

// 2. Haut de page categorie : degrade (A) ou aplat (B), en clair et en sombre A
const haut = (theme, v) => themed(theme, `<section class="band ${v === 'A' ? 'grad' : 'flat'}"><h3>${esc(cat.h1)}</h3><p>Le mieux classé à l'Impact Score parmi ${esc(cat.total)} produits comparés, avec les offres de neuf, d'occasion et de reconditionné.</p>
<div class="chips"><span class="chip">Tous</span>${cat.sousCategories.map((s) => `<span class="chip">${esc(s)}</span>`).join('')}</div></section>${carte(tvBon)}${carte(tvMauvais)}`)
page('categorie-haut.html', 'Haut de page catégorie : dégradé cyan (A) ou aplat (B)', [
  'Variante A : dégradé #00DE9F vers #00A1C2 sur l\'accueil et les catégories, texte foncé (#002B38, 4,90:1 au point le plus sombre). Variante B : dégradé sur l\'accueil seulement ; catégories en aplat menthe (surface.band) avec un filet vert d\'action, texte des rôles ordinaires.',
  `Données : /televiseurs (${esc(cat.total)} produits, sous-catégories réelles). Chapô réécrit sur le ton « expert » pour la maquette (texte actuel : « ${esc(cat.intro.slice(0, 60))}... »).`],
  `<div class="grid c2">${['A', 'B'].map((v) => `<div class="col"><h2>${v === 'B' ? reco('Variante B : aplat') : 'Variante A : dégradé'}</h2>${haut('clair', v)}${haut('sombre-a', v)}</div>`).join('')}</div>`)

// 3. En-tete et barre du bas mobile
const entete = (t) => themed(t, `<div class="phone" style="max-width:none"><div class="hdr"><span class="logo"><img src="${logoFor(t)}" alt="">Nudger</span><span class="search">Rechercher un produit, une marque, un GTIN</span><span class="ico s" aria-label="Rechercher">&#9906;</span><span class="ico" aria-label="Menu">&#9776;</span></div>
<div style="padding:12px">${carte(lvClic)}</div><div class="bar"><span><span class="mute">dès</span> <b>${fr(+lvClic.prixMin)} &euro;</b><br><span class="mute">${lvClic.offres} offre</span></span><button class="btn focus" type="button">Voir l'offre</button></div></div>`)
page('entete-barre-mobile.html', 'En-tête et barre du bas mobile', ['En-tête : surface.header, logo proposé en sombre (forme actuelle, dégradé de marque). Barre du bas : surface.raised, bouton d\'action vert à texte foncé dans les trois thèmes, anneau de focus visible sur le bouton (focus.ring à 2 px).'],
  `<div class="grid c3">${Object.keys(THEMES).map((t) => `<div class="col"><h2>${t === 'sombre-a' ? reco(THEMES[t]) : THEMES[t]}</h2>${entete(t)}</div>`).join('')}</div>`)

// 4. Bloc d'etats, liens et boutons
const etats = (t) => themed(t, `<div class="state success" role="status"><span>&#10003;</span><span><b>Alerte de prix créée</b>Vous serez prévenu si ${esc(llBon.nom)} passe sous ${fr(+llBon.prixMin)} &euro;.</span></div>
<div class="state warning"><span>!</span><span><b>Offre à vérifier</b>Le prix de ce marchand date de plus de 48 h.</span></div>
<div class="state error" role="alert"><span>&#10005;</span><span><b>Recherche indisponible</b>Le service ne répond pas. Réessayez dans un instant.</span></div>
<div class="state info"><span>i</span><span><b>Source EPREL</b>Classe énergie et consommation lues dans la base européenne.</span></div>
<p style="color:var(--text-primary)">Texte principal, <span style="color:var(--text-secondary)">texte secondaire</span>, <span style="color:var(--text-tertiary)">texte tertiaire</span>. <a href="#">Lien</a>, <a class="v" href="#">lien visité</a>, <span class="acc">texte d'accent</span>.</p>
<div class="row" style="justify-content:flex-start"><button class="btn" type="button">Voir les offres</button><button class="btn focus" type="button">Focus</button><button class="btn2" type="button">Comparer</button></div>`)
page('etats.html', 'États, liens et boutons', ['Succès, alerte, erreur, info : fond teinté, texte et icône de même couleur, toujours avec un libellé (jamais la couleur seule). Liens soulignés dans le texte.'],
  `<div class="grid c3">${Object.keys(THEMES).map((t) => `<div class="col"><h2>${t === 'sombre-a' ? reco(THEMES[t]) : THEMES[t]}</h2>${etats(t)}</div>`).join('')}</div>`)

// 5. Logos sur les surfaces proposees, contraste de chaque arret de degrade (objet graphique : 3:1)
const surf = [['clair', 'surface.header'], ['sombre-a', 'surface.header'], ['sombre-a', 'surface.page'], ['sombre-b', 'surface.header'], ['sombre-b', 'surface.page']]
const logoRows = Object.entries(LOGOS).map(([nom, s]) => {
  const cells = surf.map(([t, r]) => { const bg = roles.themes[t][r]; const min = Math.min(...stops(s).map((c) => ratio(c, bg))); return `<td style="background:${bg};color:${roles.themes[t]['text.primary']}"><img src="${uri(s)}" alt="" width="48" height="48" style="vertical-align:middle"> <b>${fr(min)}:1</b> ${min >= 3 ? 'ok' : 'sous 3:1'}</td>` }).join('')
  return `<tr><th>${esc(nom)}</th>${cells}</tr>`
}).join('')
page('logo-sombre.html', 'Logo sur les surfaces claires et sombres', ['Contraste minimal entre les arrêts du dégradé du logo et la surface (objet graphique, seuil 3:1). logo-inversed.svg est un miroir du picto, pas une version pour fond sombre ; les logos sombres actuels sont corail et pêche, hors marque.'],
  `<div class="grid"><table><tr><th>Fichier</th>${surf.map(([t, r]) => `<th>${THEMES[t]}<br>${r} ${roles.themes[t][r]}</th>`).join('')}</tr>${logoRows}</table></div>`)

// 6. Roles et matrice
const rows = matrice(roles)
const keys = [...new Set(rows.map((r) => `${r.fg}|${r.bg}|${r.type}`))]
const td = (r) => `<td><span class="sw" style="background:${r.fgHex}"></span><span class="sw" style="background:${r.bgHex}"></span>${fr(r.ratio)}${r.type === 'info' ? ' (info)' : r.ok ? '' : ' ÉCHEC'}</td>`
page('roles.html', 'Rôles de couleur et matrice de contraste', ['Chaque couple texte ou composant / fond, mesuré par contraste-roles.mjs (WCAG 2.x). Seuils : texte 4,5:1, composant 3:1.'],
  `<div class="grid"><table><tr><th>Couple</th><th>Type</th>${Object.values(THEMES).map((t) => `<th>${t}</th>`).join('')}</tr>${keys.map((k) => { const [fg, bg, type] = k.split('|'); return `<tr><td>${fg} / ${bg}</td><td>${type}</td>${Object.keys(THEMES).map((t) => td(rows.find((r) => r.theme === t && r.fg === fg && r.bg === bg && r.type === type))).join('')}</tr>` }).join('')}</table></div>`)
console.log('maquettes ecrites dans', out)
