#!/usr/bin/env node
// Captures PNG des maquettes de typographie (GOU-3623), à 390 et 1440 px de large.
// @playwright/test est pris dans frontend/node_modules (pnpm install) ; CHROME_PATH désigne le Chromium.
// Usage : node docs/design/outils/captures-maquettes.mjs [dossier des maquettes]
import { readdirSync } from 'node:fs'
import { createRequire } from 'node:module'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const racine = resolve(import.meta.dirname, '../../..')
const { chromium } = createRequire(join(racine, 'frontend/package.json'))('@playwright/test')
const dossier = resolve(process.argv[2] ?? join(racine, 'docs/design/maquettes/typographie'))
const LARGEURS = [390, 1440]

const navigateur = await chromium.launch({ executablePath: process.env.CHROME_PATH })
try {
  for (const fichier of readdirSync(dossier).filter(f => f.endsWith('.html'))) {
    const comparatif = fichier.startsWith('comparatif')
    for (const largeur of comparatif ? [1700] : LARGEURS) {
      const page = await navigateur.newPage({ viewport: { width: largeur, height: 900 } })
      await page.goto(pathToFileURL(join(dossier, fichier)).href, { waitUntil: 'load' })
      await page.evaluate(() => document.fonts.ready)
      const nom = fichier.replace('.html', comparatif ? '.png' : `-${largeur}.png`)
      await page.screenshot({ path: join(dossier, 'captures', nom), fullPage: true })
      await page.close()
      console.log(nom)
    }
  }
} finally {
  await navigateur.close()
}
