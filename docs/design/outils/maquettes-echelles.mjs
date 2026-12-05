// GOU-3625 : planche des echelles proposees (espacements, arrondis A/B, ombres A/B en clair et en sombre, animations,
// icones), avec les comptes de l'inventaire (inventaire-echelles.mjs).
// Usage : MDI_JS=<chemin de @mdi/js/mdi.js> node docs/design/outils/maquettes-echelles.mjs docs/design/maquettes/echelles
// Ecrit <dossier>/echelles.html (page autonome, CSS inline, police et images locales, icones MDI en SVG inline).
// Propositions seulement : rien n'est applique au site. Couleurs : roles proposes par GOU-3622 (version du 04/12).
import fs from 'node:fs'
import path from 'node:path'

const dir = process.argv[2]
const mdi = await import(process.env.MDI_JS || '@mdi/js')
const inv = JSON.parse(fs.readFileSync(path.join(dir, 'mesures', 'inventaire-2026-12-04.json'), 'utf8'))
const bandeau = JSON.parse(fs.readFileSync(path.join(dir, '..', 'bandeau', 'donnees-prod.json'), 'utf8'))
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])
const nf = (n) => new Intl.NumberFormat('fr-FR').format(n)
const RACINE = '../../../..'

// Comptes par equivalent px des espacements (CSS + classes Vuetify), lus dans l'inventaire.
const parPx = new Map()
for (const v of inv.categories.espacements.parEquivalentPx) parPx.set(+v.px, v.occurrences)
const compte = (px) => (parPx.has(px) ? nf(parPx.get(px)) : 'n/a')

const ESPACEMENTS = [
  [1, 4, 'pa-1', "écart icône et texte, intérieur d'une pastille"],
  [2, 8, 'pa-2', 'éléments liés : puces, boutons groupés, ligne de méta'],
  [3, 12, 'pa-3', "intérieur d'une carte de liste, titre et texte"],
  [4, 16, 'pa-4', "marge de page sur mobile, intérieur d'une carte"],
  [5, 24, 'pa-6', "marge de page sur ordinateur, blocs d'une section"],
  [6, 32, 'pa-8', 'entre deux sections sur mobile'],
  [7, 48, 'pa-12', 'entre deux sections sur ordinateur'],
  [8, 64, 'pa-16', "grands vides : pied de page, haut de l'accueil"],
]
const RETIRES = [[20, 'pa-5'], [40, 'pa-10'], [56, 'pa-14']]

const icone = (nom, taille) => `<svg width="${taille}" height="${taille}" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="${mdi[nom]}"/></svg>`
const ICONES = [['mdiArrowRight', 'mdi-arrow-right'], ['mdiChevronDown', 'mdi-chevron-down'], ['mdiMagnify', 'mdi-magnify'], ['mdiOpenInNew', 'mdi-open-in-new'], ['mdiInformationOutline', 'mdi-information-outline'], ['mdiClose', 'mdi-close'], ['mdiShieldCheckOutline', 'mdi-shield-check-outline'], ['mdiLeaf', 'mdi-leaf'], ['mdiFilterVariant', 'mdi-filter-variant'], ['mdiHeartOutline', 'mdi-heart-outline']]

// Une bonne et une mauvaise note (lave-linge) ; les lave-vaisselle sont dans les maquettes du lot A (GOU-3622).
const BON = bandeau.produits.find((x) => x.gtin === '6921081515426')
const MAUVAIS = bandeau.produits.find((x) => x.gtin === '8806098652136')
const carte = (cls, p = BON) => `<article class="card ${cls}"><img src="../bandeau/${esc(p.vignette)}" alt="" width="80" height="80"><div><p class="name">${esc(p.nom)}</p><p class="sub">${p.offres} offres comparées</p><div class="row"><span class="score ${p.note >= 14 ? 'high' : p.note >= 10 ? 'mid' : 'low'}">${String(p.note).replace('.', ',')}<small>/20</small></span><span class="chip">Neuf</span></div><div class="row"><a class="btn" href="#">Voir les offres</a></div></div></article>`

const CSS = `@font-face{font-family:'Hanken Grotesk';src:url('${RACINE}/frontend/app/assets/fonts/HankenGrotesk/HankenGrotesk-Regular.woff2') format('woff2')}
.clair{--surface-page:#F4F4F4;--surface-card:#FFFFFF;--surface-raised:#FFFFFF;--text-primary:#004A63;--text-secondary:#3B5A65;--text-on-action:#004A63;--action-bg:#00DE9F;--border-subtle:#DDE3E5;--border-control:#7D8F96;--score-high-bg:#DCFAE6;--score-high-text:#085D3A;--score-low-bg:#FEE4E2;--score-low-text:#912018;--shadow-rgb:0,43,56;--shadow-a:1}
.sombre{--surface-page:#0F1A1F;--surface-card:#16232A;--surface-raised:#1E2D35;--text-primary:#E9F0F2;--text-secondary:#B4C4CA;--text-on-action:#004A63;--action-bg:#00DE9F;--border-subtle:#2A3B43;--border-control:#6E848D;--score-high-bg:#053321;--score-high-text:#75E0A7;--score-low-bg:#55160C;--score-low-text:#FDA29B;--shadow-rgb:0,0,0;--shadow-a:3.5}
:root{--space-1:4px;--space-2:8px;--space-3:12px;--space-4:16px;--space-5:24px;--space-6:32px;--space-7:48px;--space-8:64px;
--duree-courte:120ms;--duree-moyenne:200ms;--duree-longue:300ms;--courbe-standard:cubic-bezier(.2,0,0,1);--courbe-entree:cubic-bezier(0,0,0,1);--courbe-sortie:cubic-bezier(.3,0,1,1)}
.ra{--radius-controle:8px;--radius-carte:16px}.rb{--radius-controle:4px;--radius-carte:8px}
*{box-sizing:border-box}body{margin:0;font:15px/1.5 'Hanken Grotesk',system-ui,sans-serif;color:#004A63;background:#fff}
.doc{max-width:1200px;margin:auto;padding:var(--space-5) var(--space-4) var(--space-8)}h1{font-size:26px;line-height:32px;margin:0 0 var(--space-2)}
h2{font-size:20px;line-height:26px;margin:var(--space-7) 0 var(--space-2);padding-top:var(--space-4);border-top:1px solid #DDE3E5}h3{font-size:16px;margin:var(--space-4) 0 var(--space-2)}
p{margin:var(--space-1) 0;max-width:880px}.mute{color:#3B5A65;font-size:13px}.reco{display:inline-block;background:#00DE9F;color:#004A63;border-radius:4px;padding:0 6px;font-size:12px;font-weight:700;margin-left:6px;vertical-align:middle}
.tbl{overflow-x:auto;max-width:880px}table{border-collapse:collapse;font-size:13px;margin:var(--space-2) 0;width:100%}td,th{border:1px solid #DDE3E5;padding:4px 8px;text-align:left;vertical-align:middle}th{background:#F4F4F4}
.bar{height:16px;background:#00DE9F;border-radius:2px}
.cols{display:grid;gap:var(--space-4)}@media(min-width:900px){.cols{grid-template-columns:1fr 1fr}}
.panel{background:var(--surface-page);color:var(--text-primary);border-radius:12px;padding:var(--space-4)}.panel>.lab{font-size:13px;color:var(--text-secondary);margin:0 0 var(--space-3)}
.card{background:var(--surface-card);border-radius:var(--radius-carte,16px);padding:var(--space-3);display:grid;grid-template-columns:80px 1fr;gap:var(--space-3);margin-bottom:var(--space-3)}
.card img{width:80px;height:80px;object-fit:contain;background:#fff;border-radius:var(--radius-controle,8px)}
.name{font-weight:700;margin:0;font-size:15px;line-height:20px}.sub{font-size:13px;color:var(--text-secondary);margin:2px 0 0}
.row{display:flex;align-items:center;justify-content:space-between;gap:var(--space-2);margin-top:var(--space-2)}
.score.high{--score-bg:var(--score-high-bg);--score-text:var(--score-high-text)}.score.low{--score-bg:var(--score-low-bg);--score-text:var(--score-low-text)}.score{background:var(--score-bg);color:var(--score-text);border-radius:var(--radius-controle,8px);padding:2px var(--space-2);font-weight:700}.score small{font-weight:400;font-size:12px}
.chip{border:1px solid var(--border-control);border-radius:999px;padding:2px var(--space-3);font-size:13px}
.btn{background:var(--action-bg);color:var(--text-on-action);border-radius:var(--radius-controle,8px);padding:0 var(--space-4);min-height:44px;display:inline-flex;align-items:center;font-weight:700;text-decoration:none;transition:background-color var(--duree-courte) var(--courbe-standard)}
.btn:hover{background:#00CC92}
.field{border:1px solid var(--border-control);border-radius:var(--radius-controle,8px);padding:var(--space-2) var(--space-3);background:var(--surface-card);color:var(--text-secondary);font-size:14px;margin-bottom:var(--space-3)}
/* Ombres : A = carte a plat avec filet, ombre reservee a ce qui passe au-dessus ; B = cartes ombrees au repos */
.o-a .card{border:1px solid var(--border-subtle);box-shadow:none;transition:box-shadow var(--duree-courte) var(--courbe-standard)}
.o-a .card:hover,.o-a .card.survol{box-shadow:0 4px 12px rgba(var(--shadow-rgb),calc(.10 * var(--shadow-a)))}
.o-b .card{border:0;box-shadow:0 1px 2px rgba(var(--shadow-rgb),calc(.08 * var(--shadow-a))),0 1px 3px rgba(var(--shadow-rgb),calc(.06 * var(--shadow-a)))}
.o-b .card.survol{box-shadow:0 4px 12px rgba(var(--shadow-rgb),calc(.10 * var(--shadow-a)))}
.sombre .card.survol,.sombre .menu{background:var(--surface-raised)}
.menu{background:var(--surface-card);border-radius:12px;padding:var(--space-2) 0;max-width:220px;box-shadow:0 12px 32px rgba(var(--shadow-rgb),calc(.18 * var(--shadow-a)));font-size:14px}.menu div{padding:var(--space-2) var(--space-4)}
.niveaux{display:grid;grid-template-columns:1fr;gap:var(--space-3)}@media(min-width:700px){.niveaux{grid-template-columns:repeat(3,1fr)}}.niveau{background:var(--surface-card);border-radius:12px;padding:var(--space-4) var(--space-3);font-size:13px;min-height:84px}
.n1{border:1px solid var(--border-subtle)}.n2{box-shadow:0 4px 12px rgba(var(--shadow-rgb),calc(.10 * var(--shadow-a)))}.n3{box-shadow:0 12px 32px rgba(var(--shadow-rgb),calc(.18 * var(--shadow-a)))}
.sombre .n2,.sombre .n3{background:var(--surface-raised)}
.radii{display:flex;gap:var(--space-4);flex-wrap:wrap;align-items:flex-end}.radii div{width:88px;height:64px;background:#E6F6F1;border:1px solid #7D8F96;display:grid;place-items:center;font-size:12px}
.icons{display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:var(--space-2)}.icons div{border:1px solid #DDE3E5;border-radius:8px;padding:var(--space-2) var(--space-3);display:flex;align-items:center;gap:var(--space-2);font-size:12px}
.sizes{display:flex;gap:var(--space-5);align-items:flex-end;margin:var(--space-3) 0}.sizes span{display:flex;flex-direction:column;align-items:center;gap:var(--space-1);font-size:12px}
@media (prefers-reduced-motion: reduce){*{transition-duration:.01ms !important;animation-duration:.01ms !important}}`

const lignesEspace = ESPACEMENTS.map(([n, px, cls, usage]) => `<tr><td><code>--space-${n}</code></td><td>${px} px</td><td><code>${cls}</code></td><td><div class="bar" style="width:${px * 2}px"></div></td><td>${compte(px)}</td><td>${usage}</td></tr>`).join('')
const lignesRetires = RETIRES.map(([px, cls]) => `<tr><td>retiré</td><td>${px} px</td><td><code>${cls}</code></td><td><div class="bar" style="width:${px * 2}px;background:#DDE3E5"></div></td><td>${compte(px)}</td><td>ramené au cran voisin au lot Fondations</td></tr>`).join('')

const ombres = (theme, lab) => `<div class="cols">${[['o-a', 'A : à plat, filet ; ombre au survol et au-dessus', true], ['o-b', 'B : cartes ombrées au repos', false]].map(([cls, t, reco]) => `<div class="panel ${theme} ${cls}"><p class="lab">${lab}, ${t}${reco ? '<span class="reco">recommandé</span>' : ''}</p><p class="lab">Au repos</p>${carte('')}<p class="lab">Au survol ou active</p>${carte('survol', MAUVAIS)}<p class="lab">Menu ouvert (niveau 3)</p><div class="menu"><div>Trier : Impact Score</div><div>Prix croissant</div><div>Nombre d'offres</div></div></div>`).join('')}</div>`

const html = `<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>Échelles proposées : espacements, arrondis, ombres, animations, icônes (GOU-3625)</title><style>${CSS}</style></head><body class="clair"><div class="doc">
<h1>Échelles proposées : espacements, arrondis, ombres, animations, icônes</h1>
<p>Lot D de la phase 3 DA (GOU-3625). Chaque échelle part de l'inventaire du code (commit ${esc(inv.meta.commit)}, <code>mesures/inventaire-2026-12-04.md</code>). Couleurs : rôles de GOU-3622 (04/12), clair et sombre « A ». Données produit : nudger.fr ${esc(bandeau.version)}.</p>
<p class="mute">Proposition, non appliquée au site. Générée par docs/design/outils/maquettes-echelles.mjs.</p>

<h2>1. Espacements : 8 crans sur une base de 4 px</h2>
<p>Aujourd'hui : 168 valeurs distinctes en CSS, 87 % déjà sur la grille de 4 px. Les 13 % restants viennent surtout de rem non ronds (0.35rem = 5,6 px, 50 fois ; 0.6rem = 9,6 px ; 0.4rem = 6,4 px) et de 6 et 10 px. La carte <code>$spacers</code> de Vuetify garde 12 crans ; on en garde 8, nommés.</p>
<div class="tbl"><table><thead><tr><th>Jeton</th><th>Valeur</th><th>Classe Vuetify</th><th></th><th>Usages actuels</th><th>Rôle</th></tr></thead><tbody>${lignesEspace}${lignesRetires}</tbody></table></div>

<h2>2. Arrondis : 3 niveaux plus la pilule</h2>
<p>Aujourd'hui : 41 valeurs distinctes ; les plus fréquentes sont 999 px (48), 16 px (43), 12 px (35), 8 px (25), 18 et 20 px (42 à elles deux) ; la prop <code>rounded="xl"</code> (24 px) sert 59 fois. La fiche v3, référence non rouverte, utilise 16 px et la pilule : B s'appliquerait hors fiche produit, et la fiche garderait ses 16 px.</p>
<div class="radii">${[[4, 'petit'], [8, 'contrôle'], [16, 'carte'], [999, 'pilule']].map(([r, n]) => `<div style="border-radius:${r}px">${n} ${r === 999 ? '' : r + ' px'}</div>`).join('')}</div>
<div class="cols" style="margin-top:16px"><div class="panel clair ra"><p class="lab">A : doux (contrôle 8 px, carte 16 px), comme la fiche v3<span class="reco">recommandé</span></p>${carte('')}${carte('', MAUVAIS)}<div class="field">Rechercher un produit</div></div><div class="panel clair rb"><p class="lab">B : net (contrôle 4 px, carte 8 px), hors fiche produit</p>${carte('')}${carte('', MAUVAIS)}<div class="field">Rechercher un produit</div></div></div>
<div class="tbl"><table><thead><tr><th>Jeton</th><th>A</th><th>B</th><th>Usage</th></tr></thead><tbody><tr><td><code>--radius-s</code></td><td>4 px</td><td>2 px</td><td>étiquettes carrées, barres de progression</td></tr><tr><td><code>--radius-m</code></td><td>8 px</td><td>4 px</td><td>boutons, champs, pastille de note, vignettes</td></tr><tr><td><code>--radius-l</code></td><td>16 px</td><td>8 px</td><td>cartes, encarts, dialogues, bandeaux</td></tr><tr><td><code>--radius-full</code></td><td>999 px</td><td>999 px</td><td>puces, avatars, boutons ronds</td></tr></tbody></table></div>

<h2>3. Ombres : 3 niveaux, version sombre</h2>
<p>Aujourd'hui : 133 ombres distinctes (168 écrites en dur), de teintes variées (noir, #0F172A, couleurs du thème). 23 props <code>elevation</code> valent plus de 5 et ne dessinent rien : Vuetify 4 ne génère que <code>.elevation-0</code> à <code>-5</code>. Proposition : une ombre teintée du bleu-pétrole de la marque (#002B38) en clair ; en sombre, l'élévation passe par une surface plus claire (<code>surface.raised</code>) et une ombre noire plus dense.</p>
<div class="niveaux clair" style="margin:12px 0">${['n1', 'n2', 'n3'].map((n, i) => `<div class="niveau ${n}"><b>Niveau ${i + 1}</b><br>${['carte au repos : filet 1 px, sans ombre', 'survol, barre collante, carte active : 0 4px 12px, 10 %', 'menu, dialogue, tiroir : 0 12px 32px, 18 %'][i]}</div>`).join('')}</div>
<div class="niveaux sombre panel" style="margin:12px 0">${['n1', 'n2', 'n3'].map((n, i) => `<div class="niveau ${n}"><b>Niveau ${i + 1}, sombre</b><br>${['surface.card et filet border.subtle', 'surface.raised et ombre noire 35 %', 'surface.raised et ombre noire 63 %'][i]}</div>`).join('')}</div>
${ombres('clair', 'Clair')}
<div style="height:16px"></div>
${ombres('sombre', 'Sombre')}

<h2>4. Animations : 3 durées, 3 courbes</h2>
<p>Aujourd'hui : 18 durées (200 ms 97 fois, puis 300, 160, 250 ms), 8 courbes (<code>ease</code> 171 fois), <code>transition: all</code> 5 fois, 10 <code>@keyframes</code>. Seuls 10 fichiers sur 68 qui animent respectent <code>prefers-reduced-motion</code> ; la classe <code>.accessibility-reduced-motion</code> suit le réglage du site, pas celui du système.</p>
<div class="tbl"><table><thead><tr><th>Jeton</th><th>Valeur</th><th>Usage</th></tr></thead><tbody>
<tr><td><code>--duree-courte</code></td><td>120 ms</td><td>survol, appui, focus, changement de couleur</td></tr>
<tr><td><code>--duree-moyenne</code></td><td>200 ms</td><td>accordéon, onglets, fondu, apparition d'une puce</td></tr>
<tr><td><code>--duree-longue</code></td><td>300 ms</td><td>dialogue, tiroir, feuille mobile</td></tr>
<tr><td><code>--courbe-standard</code></td><td>cubic-bezier(.2, 0, 0, 1)</td><td>tout ce qui reste à l'écran</td></tr>
<tr><td><code>--courbe-entree</code></td><td>cubic-bezier(0, 0, 0, 1)</td><td>ce qui entre (dialogue, menu)</td></tr>
<tr><td><code>--courbe-sortie</code></td><td>cubic-bezier(.3, 0, 1, 1)</td><td>ce qui sort</td></tr></tbody></table></div>
<p>Règles : propriétés nommées, jamais <code>transition: all</code> ; pas d'animation d'entrée des bandeaux, pas de parallaxe, pas d'animation infinie hors chargement ; une règle globale <code>@media (prefers-reduced-motion: reduce)</code> ramène durées et animations à 0,01 ms, et la classe du site s'y ajoute. Passer la souris sur le bouton « Voir les offres » montre la durée courte.</p>

<h2>5. Icônes : MDI gardée, 4 tailles</h2>
<p>Aujourd'hui : 180 icônes MDI distinctes, 382 usages, servies en SVG par le registre <code>app/utils/mdi-icons.ts</code> (301 entrées, 125 sans usage), plus 115 imports directs de <code>@mdi/js</code> hors registre. 22 tailles différentes (18 px 51 fois, 20, small, 28...). 4 icônes utilisées manquent au registre et s'affichent vides : <code>mdi-sparkles</code>, <code>mdi-emoticon-thought</code>, <code>mdi-leaf-outline</code>, <code>mdi-navigation-private</code>.</p>
<div class="sizes">${[16, 20, 24, 32].map((s) => `<span>${icone('mdiShieldCheckOutline', s)}${s} px</span>`).join('')}</div>
<div class="tbl"><table><thead><tr><th>Taille</th><th>Usage</th></tr></thead><tbody><tr><td>16 px</td><td>dans une ligne de texte de 14 px (méta, fil d'Ariane)</td></tr><tr><td>20 px</td><td>boutons, champs, puces</td></tr><tr><td>24 px</td><td>navigation, barre du bas, actions seules (dans une zone de 44 px)</td></tr><tr><td>32 px</td><td>en-tête de section ou état vide, au plus</td></tr></tbody></table></div>
<div class="icons">${ICONES.map(([k, n]) => `<div>${icone(k, 20)}<code>${n}</code></div>`).join('')}</div>
<p>Règles : une seule famille (MDI) ; contour par défaut, plein pour l'état actif ; couleur <code>currentColor</code> ; décorative = <code>aria-hidden</code> ; une icône seule a un libellé accessible et une zone de 44 px ; pas d'émoji en guise d'icône dans l'interface. Poids ajouté : 0 (déjà en SVG à la demande). Changer de famille (Lucide ou Phosphor, trait plus fin) toucherait les 180 icônes pour un gain de style discutable : non proposé, sauf demande de Goulven.</p>
</div></body></html>
`
fs.writeFileSync(path.join(dir, 'echelles.html'), html)
console.error('echelles.html ecrit', parPx.size ? '' : '(comptes par px absents : cle de l inventaire a verifier)')
