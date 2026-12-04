// GOU-3622 : matrice de contraste des roles de couleur proposes (WCAG 2.x).
// Usage : node contraste-roles.mjs [sortie.md]   (sans dependance ; code 1 si un couple est sous son seuil)
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))

export const hexToRgb = (hex) => {
  const h = hex.replace('#', '')
  return [0, 2, 4].map((i) => parseInt(h.slice(i, i + 2), 16))
}
export const luminance = (hex) => {
  const [r, g, b] = hexToRgb(hex).map((v) => {
    const c = v / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}
export const ratio = (a, b) => {
  const [x, y] = [luminance(a), luminance(b)]
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05)
}
export const SEUILS = { texte: 4.5, 'grand-texte': 3, composant: 3, info: 0 }
export const loadRoles = () => JSON.parse(fs.readFileSync(path.join(here, 'couleurs-roles.json'), 'utf8'))

// Couples interdits par la regle « #00DE9F et #00A1C2 jamais en texte sur fond clair » : mesures pour memoire.
const INTERDITS = [['#00DE9F', 'surface.card'], ['#00DE9F', 'surface.page'], ['#00A1C2', 'surface.card'], ['#00A1C2', 'surface.page']]

export const matrice = (roles) => {
  const rows = []
  for (const [theme, t] of Object.entries(roles.themes)) {
    for (const c of roles.couples) {
      for (const bg of c.bg) {
        const r = ratio(t[c.fg], t[bg])
        const seuil = SEUILS[c.type]
        rows.push({ theme, fg: c.fg, bg, fgHex: t[c.fg], bgHex: t[bg], ratio: r, type: c.type, seuil, ok: r >= seuil, note: c.note || '' })
      }
    }
  }
  return rows
}

const fmt = (r) => r.toFixed(2).replace('.', ',')

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const roles = loadRoles()
  const rows = matrice(roles)
  const themes = Object.keys(roles.themes)
  const out = ['# Matrice de contraste des roles proposes (GOU-3622)', '',
    'Genere par `docs/design/outils/contraste-roles.mjs` depuis `couleurs-roles.json` (formule WCAG 2.x). Seuils : texte 4,5:1, grand texte et composant 3:1, `info` sans seuil.', '',
    `| Couple (texte ou composant / fond) | Type | ${themes.join(' | ')} |`, `|---|---|${themes.map(() => '---').join('|')}|`]
  const keys = [...new Set(rows.map((r) => `${r.fg}|${r.bg}|${r.type}`))]
  for (const k of keys) {
    const [fg, bg, type] = k.split('|')
    const cells = themes.map((th) => {
      const r = rows.find((x) => x.theme === th && x.fg === fg && x.bg === bg && x.type === type)
      return `${r.fgHex} / ${r.bgHex} : **${fmt(r.ratio)}** ${r.ok ? (type === 'info' ? '(info)' : 'ok') : 'ECHEC'}`
    })
    out.push(`| \`${fg}\` / \`${bg}\` | ${type} | ${cells.join(' | ')} |`)
  }
  out.push('', '## Couples interdits (regle : #00DE9F et #00A1C2 jamais en texte sur fond clair)', '', '| Texte | Fond (clair) | Contraste |', '|---|---|---|')
  for (const [fg, bg] of INTERDITS) out.push(`| ${fg} | \`${bg}\` ${roles.themes.clair[bg]} | ${fmt(ratio(fg, roles.themes.clair[bg]))} |`)
  const fails = rows.filter((r) => !r.ok)
  out.push('', `Couples mesures : ${rows.length} ; sous le seuil : ${fails.length}.`, '')
  const md = out.join('\n')
  if (process.argv[2]) fs.writeFileSync(process.argv[2], md)
  else console.log(md)
  for (const f of fails) console.error(`ECHEC ${f.theme} ${f.fg} ${f.fgHex} / ${f.bg} ${f.bgHex} = ${fmt(f.ratio)} < ${f.seuil}`)
  process.exit(fails.length ? 1 : 0)
}
