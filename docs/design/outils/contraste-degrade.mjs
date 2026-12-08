// GOU-3853 : contraste de chaque texte et puce du bandeau de categorie pose sur le degrade (choix 1 A de Goulven),
// mesure a chaque arret du degrade (debut, milieu, fin), en clair et en sombre A (gris-bleu petrole), formule WCAG 2.x.
// Le milieu est la moyenne sRGB des deux arrets, arrondie a l'entier par canal : un degrade CSS ecrit en hexadecimal
// s'interpole en sRGB. Un balayage de 101 points du degrade verifie que le pire cas tombe bien sur un arret.
// Couples « v0 » : la maquette categorie-haut du 04/12 telle quelle. Couples « v1 » : bandeau retenu, correction comprise.
// Usage : node contraste-degrade.mjs [sortie.md]   (sans dependance ; code 1 si un couple v1 passe sous son seuil)
import fs from 'node:fs'
import { fileURLToPath } from 'node:url'
import { hexToRgb, loadRoles, ratio, SEUILS } from './contraste-roles.mjs'

const THEMES = { clair: 'Clair', 'sombre-a': 'Sombre A (gris-bleu pétrole)' }
const hex = (rgb) => '#' + rgb.map((v) => Math.round(v).toString(16).padStart(2, '0')).join('').toUpperCase()
const mix = (a, b, t) => hex(hexToRgb(a).map((v, i) => v + (hexToRgb(b)[i] - v) * t))
// Couleur semi-transparente posee sur un fond opaque (alpha en 0..1).
const surFond = (fg, alpha, bg) => hex(hexToRgb(fg).map((v, i) => v * alpha + hexToRgb(bg)[i] * (1 - alpha)))
const fmt = (r) => r.toFixed(2).replace('.', ',')

// Elements du bandeau de categorie (modele commun de bandeau-en-tete.md : fil d'Ariane, h1, meta, intro, puces).
// fg(t, arret) : couleur de premier plan ; bg(t, arret) : fond mesure (l'arret lui-meme, ou la puce posee dessus).
const ELEMENTS = [
  { nom: 'Titre h1 (28 à 40 px, 700)', type: 'grand-texte', v: 'v0 et v1', fg: (t) => t['text.on-gradient'] },
  { nom: "Fil d'Ariane : liens soulignés et page courante (14 px)", type: 'texte', v: 'v1', fg: (t) => t['text.on-gradient'] },
  { nom: 'Ligne de méta (14 px)', type: 'texte', v: 'v1', fg: (t) => t['text.on-gradient'] },
  { nom: 'Intro, sous-titre (15 à 16 px)', type: 'texte', v: 'v0 et v1', fg: (t) => t['text.on-gradient'] },
  // Puce telle que dessinee le 04/12 : blanche a 92 % sans contour en clair, surface.card sans contour en sombre.
  { nom: 'Puce v0 : forme de la puce contre le dégradé', type: 'composant', v: 'v0', fg: (t, s, th) => puceV0(t, s, th) },
  { nom: 'Puce v0 : texte de la puce', type: 'texte', v: 'v0', fg: (t, s, th) => (th === 'clair' ? '#004A63' : t['text.primary']), bg: (t, s, th) => puceV0(t, s, th) },
  // Correction : puce ordinaire (surface.card, text.primary) dont le contour 1 px prend text.on-gradient.
  { nom: 'Puce v1 : contour 1 px `text.on-gradient` contre le dégradé', type: 'composant', v: 'v1', fg: (t) => t['text.on-gradient'] },
  { nom: 'Puce v1 : texte `text.primary` sur `surface.card`', type: 'texte', v: 'v1', fg: (t) => t['text.primary'], bg: (t) => t['surface.card'] },
  { nom: 'Puce active v1 : fond `text.on-gradient` contre le dégradé', type: 'composant', v: 'v1', fg: (t) => t['text.on-gradient'] },
  { nom: 'Puce active v1 : texte `surface.card` sur `text.on-gradient`', type: 'texte', v: 'v1', fg: (t) => t['surface.card'], bg: (t) => t['text.on-gradient'] },
  { nom: 'Anneau de focus v0 : `focus.ring` contre le dégradé', type: 'composant', v: 'v0', fg: (t) => t['focus.ring'] },
  { nom: 'Anneau de focus v1 : `text.on-gradient` contre le dégradé', type: 'composant', v: 'v1', fg: (t) => t['text.on-gradient'] },
  // GOU-3886 : carte d'information d'une sous-categorie (`heroBlock`), meme regle que la puce : fond `surface.card`
  // opaque, contour 1 px `text.on-gradient` ; titre `text.primary`, corps `text.secondary`, icone `text.accent`.
  { nom: 'Carte de sous-catégorie : contour 1 px `text.on-gradient` contre le dégradé', type: 'composant', v: 'v1', fg: (t) => t['text.on-gradient'] },
  { nom: 'Carte de sous-catégorie : titre `text.primary` sur `surface.card`', type: 'texte', v: 'v1', fg: (t) => t['text.primary'], bg: (t) => t['surface.card'] },
  { nom: 'Carte de sous-catégorie : corps `text.secondary` sur `surface.card`', type: 'texte', v: 'v1', fg: (t) => t['text.secondary'], bg: (t) => t['surface.card'] },
  { nom: 'Carte de sous-catégorie : icône `text.accent` sur `surface.card`', type: 'composant', v: 'v1', fg: (t) => t['text.accent'], bg: (t) => t['surface.card'] },
]
const puceV0 = (t, arret, theme) => (theme === 'clair' ? surFond('#FFFFFF', 0.92, arret) : t['surface.card'])

export const mesures = (roles) => {
  const rows = []
  for (const theme of Object.keys(THEMES)) {
    const t = roles.themes[theme]
    const [debut, fin] = [t['gradient.start'], t['gradient.end']]
    const arrets = { debut, milieu: mix(debut, fin, 0.5), fin }
    for (const e of ELEMENTS) {
      const mesure = (s) => { const fg = e.fg(t, s, theme); const bg = e.bg ? e.bg(t, s, theme) : s; return { fg, bg, r: ratio(fg, bg) } }
      const parArret = Object.fromEntries(Object.entries(arrets).map(([k, s]) => [k, mesure(s)]))
      let pire = { r: Infinity, pos: 0 }
      for (let i = 0; i <= 100; i++) { const m = mesure(mix(debut, fin, i / 100)); if (m.r < pire.r) pire = { r: m.r, pos: i } }
      const seuil = SEUILS[e.type]
      const ok = Object.values(parArret).every((m) => m.r >= seuil) && pire.r >= seuil
      rows.push({ theme, element: e.nom, version: e.v, type: e.type, seuil, arrets, parArret, pire, ok })
    }
  }
  return rows
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const rows = mesures(loadRoles())
  const out = ['# Contraste des textes et puces sur le dégradé de catégorie, par arrêt (GOU-3853)', '',
    'Généré par `docs/design/outils/contraste-degrade.mjs` depuis `couleurs-roles.json` (formule WCAG 2.x, même calcul que `contraste-roles.mjs`). Seuils : texte 4,5:1 ; grand texte et composant (puce, anneau de focus) 3:1.',
    'Milieu : moyenne sRGB des deux arrêts, arrondie à l\'entier par canal (un dégradé CSS en hexadécimal s\'interpole en sRGB). Minimum : pire valeur sur un balayage de 101 points du dégradé, avec sa position (0 = début, 100 = fin).',
    '`v0` : maquette `categorie-haut` du 04/12 telle quelle. `v1` : bandeau retenu, correction comprise ; le script sort en code 1 si un couple `v1` passe sous son seuil.', '']
  for (const [theme, titre] of Object.entries(THEMES)) {
    const a = rows.find((r) => r.theme === theme).arrets
    out.push(`## ${titre} : ${a.debut} → ${a.fin}`, '', `| Élément | Version | Type (seuil) | Couleur | Début ${a.debut} | Milieu ${a.milieu} | Fin ${a.fin} | Minimum (position) | Résultat |`, '|---|---|---|---|---|---|---|---|---|')
    for (const r of rows.filter((x) => x.theme === theme)) {
      const p = r.parArret
      const fgs = [...new Set(Object.values(p).map((m) => m.fg))].join(', ')
      const arretsHex = Object.values(r.arrets)
      const cell = (m) => `${fmt(m.r)}${arretsHex.includes(m.bg) ? '' : ` (sur ${m.bg})`}`
      out.push(`| ${r.element} | ${r.version} | ${r.type} (${fmt(r.seuil)}) | ${fgs} | ${cell(p.debut)} | ${cell(p.milieu)} | ${cell(p.fin)} | ${fmt(r.pire.r)} (${r.pire.pos}) | ${r.ok ? 'ok' : '**ÉCHEC**'} |`)
    }
    out.push('')
  }
  const v0 = rows.filter((r) => r.version.includes('v0'))
  const v1 = rows.filter((r) => r.version.includes('v1'))
  const echecs = rows.filter((r) => !r.ok)
  out.push(`Couples mesurés : ${rows.length} (élément × thème), chacun aux 3 arrêts (${rows.length * 3} mesures) et sur 101 points. Sous le seuil : ${v0.filter((r) => !r.ok).length} sur ${v0.length} en v0, ${v1.filter((r) => !r.ok).length} sur ${v1.length} en v1.`,
    'Le minimum du balayage tombe sur un arrêt d\'extrémité, à l\'arrondi 8 bits près (positions 2 et 96 en sombre : même valeur que l\'arrêt au centième).', '')
  const md = out.join('\n')
  if (process.argv[2]) fs.writeFileSync(process.argv[2], md)
  else console.log(md)
  for (const f of echecs) console.error(`${f.version === 'v0' ? 'v0, pour memoire :' : 'ECHEC v1 :'} ${f.theme} ${f.element} : minimum ${fmt(f.pire.r)} < ${fmt(f.seuil)}`)
  process.exit(v1.some((r) => !r.ok) ? 1 : 0)
}
