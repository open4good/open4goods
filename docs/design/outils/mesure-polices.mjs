#!/usr/bin/env node
// Mesure Lighthouse des variantes de police de la phase 3 DA (GOU-3623), protocole de GOU-3579 :
// profil mobile par défaut (4G lente simulée, processeur ×4), 3 passages par page, médiane.
//
// Un seul build local du site sert toutes les variantes : un mandataire placé devant lui remplace,
// dans les feuilles CSS, les @font-face de Hanken Grotesk par ceux de la variante (plus la règle
// de titre) et, dans le HTML, le preload de police. Il sert les woff2 de la variante sous
// /fonts/variantes/ et recompresse les réponses texte (brotli) comme le serveur Nitro.
//
// Usage : node mesure-polices.mjs <url du build> <dossier des woff2> <dossier de sortie> <variante…>
// Variables : LIGHTHOUSE_BIN (lighthouse 12.8.2), CHROME_PATH (Chromium 1254), PORT_MANDATAIRE (4106),
//             PAGES (chemins séparés par des virgules), PASSAGES (3).
import { spawn } from 'node:child_process'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { basename, join, resolve, sep } from 'node:path'
import { brotliCompressSync, gzipSync } from 'node:zlib'

const [amont, dossierPolices, sortie, ...variantes] = process.argv.slice(2)
const PORT = Number(process.env.PORT_MANDATAIRE ?? 4106)
const PASSAGES = Number(process.env.PASSAGES ?? 3)
const PAGES = (process.env.PAGES ?? '/,/televiseurs,/blog/quelle-taille-de-tv-choisir-pour-son-salon').split(',')
const RACINE_AMONT = new URL('/', amont)
const RACINE_POLICES = resolve(dossierPolices) + sep
// Segment de chemin réencodé : « / » et « \\ » restent échappés, les autres séparateurs permis
// dans un chemin (RFC 3986) sont rendus tels quels.
const SEPARATEURS_PERMIS = /%(24|26|2B|2C|3A|3B|3D|40)/g
const segment = s => encodeURIComponent(decodeURIComponent(s)).replace(SEPARATEURS_PERMIS, decodeURIComponent)

const face = (famille, fichier, graisse, style = 'normal', affichage = 'swap') =>
  `@font-face{font-family:${famille};font-style:${style};font-weight:${graisse};font-display:${affichage};` +
  `src:url(/fonts/variantes/${fichier}) format("woff2")}`
// Repli ajusté sur Arial / Roboto (descripteurs de polices-typo.py) : CLS nul au remplacement.
const REPLI =
  '@font-face{font-family:"Hanken Grotesk repli";src:local("Arial"),local("ArialMT");size-adjust:100.94%;' +
  'ascent-override:99.07%;descent-override:30.02%;line-gap-override:0%}' +
  '@font-face{font-family:"Hanken Grotesk repli";src:local("Roboto");size-adjust:101.16%;' +
  'ascent-override:98.85%;descent-override:29.95%;line-gap-override:0%}' +
  ':root,.v-theme--light,.v-theme--dark{--app-font-family:"Hanken Grotesk","Hanken Grotesk repli",sans-serif}'
const VARIABLE =
  face('Hanken Grotesk', 'HankenGrotesk-var-400-800.woff2', '400 800') +
  face('Hanken Grotesk', 'HankenGrotesk-Italic-var-400-700.woff2', '400 700', 'italic') +
  REPLI
const titre = (famille, fichier, graisse) =>
  face(famille, fichier, graisse) + `h1,h2,.titre{font-family:${famille},"Hanken Grotesk","Hanken Grotesk repli",sans-serif}`

const VARIANTES = {
  actuel: { css: null, preload: ['/fonts/HankenGrotesk/HankenGrotesk-Regular.woff2'] },
  // Mêmes fichiers que le site (Regular et Italic non sous-ensemblés, copiés dans le dossier des
  // woff2), servis par le mandataire comme les variantes : la base de comparaison à chemin égal.
  'actuel-mandataire': {
    css:
      face('Hanken Grotesk', 'HankenGrotesk-Regular.woff2', 400) +
      face('Hanken Grotesk', 'HankenGrotesk-Italic.woff2', 400, 'italic'),
    preload: ['/fonts/variantes/HankenGrotesk-Regular.woff2'],
  },
  'A-variable': { css: VARIABLE, preload: ['/fonts/variantes/HankenGrotesk-var-400-800.woff2'] },
  'B-statiques': {
    css:
      face('Hanken Grotesk', 'HankenGrotesk-400.woff2', 400) +
      face('Hanken Grotesk', 'HankenGrotesk-600.woff2', 600) +
      face('Hanken Grotesk', 'HankenGrotesk-700.woff2', 700) +
      face('Hanken Grotesk', 'HankenGrotesk-Italic-400.woff2', 400, 'italic') +
      REPLI,
    preload: ['/fonts/variantes/HankenGrotesk-400.woff2'],
  },
  'T1-source-serif': {
    css: VARIABLE + titre('"Source Serif 4 titre"', 'SourceSerif4-titre-600.woff2', 600),
    preload: ['/fonts/variantes/HankenGrotesk-var-400-800.woff2'],
  },
  'T2-bricolage': {
    css: VARIABLE + titre('"Bricolage Grotesque titre"', 'BricolageGrotesque-titre-700.woff2', 700),
    preload: ['/fonts/variantes/HankenGrotesk-var-400-800.woff2'],
  },
}

const FACES_ACTUELLES = /@font-face\{font-family:Hanken Grotesk;[^}]*\}/g
const PRELOAD_ACTUEL = /<link[^>]*href="\/fonts\/HankenGrotesk\/HankenGrotesk-Regular\.woff2"[^>]*>/

let courante = VARIANTES.actuel

const transformer = (type, texte) => {
  if (!courante.css) return texte
  if (type.includes('text/css') && texte.includes('@font-face{font-family:Hanken Grotesk')) {
    let premier = true
    return texte.replace(FACES_ACTUELLES, () => (premier ? ((premier = false), courante.css) : ''))
  }
  if (type.includes('text/html')) {
    const liens = courante.preload
      .map(href => `<link rel="preload" as="font" type="font/woff2" href="${href}" crossorigin>`)
      .join('')
    return texte.replace(PRELOAD_ACTUEL, liens)
  }
  return texte
}

const mandataire = createServer(async (req, res) => {
  if (req.url.startsWith('/fonts/variantes/')) {
    const fichier = basename(req.url.split('?')[0]).replace(/[^\w.-]/g, '')
    // Le fichier servi reste dans le dossier des woff2 (CodeQL js/path-injection).
    const chemin = resolve(RACINE_POLICES, fichier)
    if (!chemin.startsWith(RACINE_POLICES)) {
      res.writeHead(404).end()
      return
    }
    try {
      const corps = readFileSync(chemin)
      res.writeHead(200, { 'content-type': 'font/woff2', 'cache-control': 'public, max-age=31536000' })
      res.end(corps)
    } catch {
      res.writeHead(404).end()
    }
    return
  }
  const { host, 'accept-encoding': encodage = '', ...entetes } = req.headers
  // Chemin relatif seulement : une URL absolue ou « //hôte » remplacerait l'hôte amont. L'URL
  // relayée part de l'origine amont, suivie du chemin réencodé et de la requête (CodeQL
  // js/request-forgery).
  let cible
  try {
    if (!/^\/(?![/\\])/.test(req.url)) throw new Error('chemin non relatif')
    const { pathname, search } = new URL(req.url, RACINE_AMONT)
    const chemin = pathname.split('/').map(segment).join('/')
    cible = new URL(RACINE_AMONT.origin + chemin + (search ? `?${search.slice(1)}` : ''))
    if (cible.origin !== RACINE_AMONT.origin) throw new Error('origine différente')
  } catch {
    res.writeHead(400).end()
    return
  }
  const reponse = await fetch(cible, { headers: entetes, redirect: 'manual' })
  const type = reponse.headers.get('content-type') ?? ''
  let corps = Buffer.from(await reponse.arrayBuffer())
  const sortants = Object.fromEntries(
    [...reponse.headers].filter(([k]) => !['content-encoding', 'content-length', 'transfer-encoding'].includes(k))
  )
  if (/text\/|javascript|json|svg/.test(type)) {
    corps = Buffer.from(transformer(type, corps.toString('utf8')))
    if (encodage.includes('br')) {
      corps = brotliCompressSync(corps)
      sortants['content-encoding'] = 'br'
    } else if (encodage.includes('gzip')) {
      corps = gzipSync(corps)
      sortants['content-encoding'] = 'gzip'
    }
  }
  res.writeHead(reponse.status, sortants)
  res.end(corps)
})

const mediane = valeurs => [...valeurs].sort((a, b) => a - b)[Math.floor(valeurs.length / 2)]

// Asynchrone : le mandataire tourne dans le même processus et doit répondre pendant la mesure.
const lighthouse = async (url, fichier) => {
  const code = await new Promise((ok, ko) => {
    const enfant = spawn(
    process.env.LIGHTHOUSE_BIN ?? 'lighthouse',
    [
      url,
      '--only-categories=performance',
      '--blocked-url-patterns=*plausible*',
      '--blocked-url-patterns=*hotjar*',
      '--chrome-flags=--headless=new --no-sandbox',
      '--output=json',
      `--output-path=${fichier}`,
      '--quiet',
    ],
    { stdio: 'inherit' }
    )
    enfant.on('error', ko)
    enfant.on('exit', ok)
  })
  if (code !== 0) throw new Error(`lighthouse ${url} : code ${code}`)
  const rapport = JSON.parse(readFileSync(fichier, 'utf8'))
  const a = rapport.audits
  const polices = a['network-requests'].details.items.filter(i => i.resourceType === 'Font')
  return {
    lcp: a['largest-contentful-paint'].numericValue,
    fcp: a['first-contentful-paint'].numericValue,
    cls: a['cumulative-layout-shift'].numericValue,
    tbt: a['total-blocking-time'].numericValue,
    score: rapport.categories.performance.score,
    policesOctets: polices.reduce((s, i) => s + i.transferSize, 0),
    polices: polices.map(i => i.url.split('/').pop()),
    elementLcp: a['largest-contentful-paint-element']?.details?.items?.[0]?.items?.[0]?.node?.nodeLabel ?? null,
  }
}

await new Promise(ok => mandataire.listen(PORT, '127.0.0.1', ok))
mkdirSync(sortie, { recursive: true })
const resultats = {}
try {
  for (const nom of variantes) {
    courante = VARIANTES[nom]
    for (const page of PAGES) {
      const passages = []
      for (let i = 1; i <= PASSAGES; i++) {
        const fichier = join(sortie, `${nom}${page.replace(/\W+/g, '_')}-${i}.json`)
        passages.push(await lighthouse(`http://127.0.0.1:${PORT}${page}`, fichier))
      }
      const m = cle => mediane(passages.map(p => p[cle]))
      resultats[`${nom} ${page}`] = {
        variante: nom,
        page,
        lcp: passages.map(p => Math.round(p.lcp)),
        lcpMedian: Math.round(m('lcp')),
        fcpMedian: Math.round(m('fcp')),
        clsMax: Math.max(...passages.map(p => p.cls)),
        tbtMedian: Math.round(m('tbt')),
        policesOctets: passages[0].policesOctets,
        polices: passages[0].polices,
        elementLcp: passages[0].elementLcp,
      }
      console.log(JSON.stringify(resultats[`${nom} ${page}`]))
    }
  }
} finally {
  mandataire.close()
  writeFileSync(join(sortie, `resultats-${variantes.join('+')}.json`), JSON.stringify(resultats, null, 2) + '\n')
}
