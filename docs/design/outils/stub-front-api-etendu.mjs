#!/usr/bin/env node
// Stub de front-api pour les mesures de la phase 3 DA (GOU-3623) : les fixtures de la CI
// (frontend/tests/ci/fixtures) plus des réponses enregistrées par enregistrer-fixture.py, pour que
// la fiche produit s'affiche sur un build local. Répond par chemin, quelle que soit la méthode ;
// 404 JSON sinon (grilles de produits liés, comme pour la catégorie).
// Usage : node stub-front-api-etendu.mjs <port> <dossier de fixtures>…
import { createServer } from 'node:http'
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

const [port, ...dossiers] = process.argv.slice(2)
const fixtures = new Map()
for (const dossier of dossiers) {
  for (const fichier of readdirSync(dossier).filter(f => f.endsWith('.json'))) {
    const { route, body } = JSON.parse(readFileSync(join(dossier, fichier), 'utf8'))
    fixtures.set(route, body)
  }
}

createServer((req, res) => {
  const chemin = new URL(req.url, 'http://stub').pathname
  const trouve = fixtures.has(chemin)
  console.log(`${trouve ? 200 : 'unstubbed'} ${req.method} ${req.url}`)
  res.writeHead(trouve ? 200 : 404, { 'content-type': 'application/json' })
  res.end(JSON.stringify(trouve ? fixtures.get(chemin) : { status: 404 }))
}).listen(Number(port), '127.0.0.1')
