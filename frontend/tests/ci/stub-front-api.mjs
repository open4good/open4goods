#!/usr/bin/env node
// Stand-in for front-api in CI (GOU-3078): serves the JSON fixtures of tests/ci/fixtures/ for the
// routes a guide page calls, and answers 404 JSON to any other route, logged as `unstubbed` so the
// CI log shows what a page asked for. No dependency: node tests/ci/stub-front-api.mjs [port].
// The fixtures are recorded from the real API: node tests/ci/record-front-api-fixtures.mjs
import { createServer } from 'node:http'
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

const FIXTURES_DIR = join(import.meta.dirname, 'fixtures')
const PORT = Number(process.argv[2] ?? process.env.STUB_FRONT_API_PORT ?? 4107)

/**
 * Fixture files carry `{ route, method?, body }`; `route` is the front-api path without query string,
 * `method` defaults to GET. Keys are `METHOD route`.
 */
export const loadFixtures = (dir = FIXTURES_DIR) =>
  new Map(
    readdirSync(dir)
      .filter(file => file.endsWith('.json'))
      .map(file => {
        const fixture = JSON.parse(readFileSync(join(dir, file), 'utf8'))
        return [`${fixture.method ?? 'GET'} ${fixture.route}`, fixture.body]
      })
  )

const fixtures = loadFixtures()

const send = (res, status, body) => {
  res.writeHead(status, { 'content-type': 'application/json' })
  res.end(JSON.stringify(body))
}

createServer((req, res) => {
  const { pathname } = new URL(req.url ?? '/', 'http://stub')
  const key = `${req.method} ${pathname}`
  if (fixtures.has(key)) {
    console.log(`[stub-front-api] 200 ${req.method} ${req.url}`)
    send(res, 200, fixtures.get(key))
    return
  }
  console.log(`[stub-front-api] unstubbed ${req.method} ${req.url}`)
  send(res, 404, { status: 404, error: 'Not stubbed', path: pathname })
}).listen(PORT, '127.0.0.1', () => {
  console.log(
    `[stub-front-api] listening on 127.0.0.1:${PORT}, routes: ${[...fixtures.keys()].join(', ')}`
  )
})
