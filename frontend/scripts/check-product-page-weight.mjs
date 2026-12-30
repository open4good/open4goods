/**
 * Weight budgets of a product page (GOU-5638): its HTML, the Nuxt data in it, and the scripts it links (`<script src>`
 * and `modulepreload`), which the browser downloads before hydration. `tests/ci/product-ssr-payload.spec.ts` applies
 * them to the TV product page of `tests/ci/fixtures/product-tv.json`, rendered by the CI build.
 *
 * Each budget is the measured value plus about 5 %. How to raise or lower one: frontend/AGENTS.md, "Weight of a
 * product page".
 */
import { gzipSync } from 'node:zlib'

const KB = 1024

export const PRODUCT_PAGE_BUDGETS = {
  html: { label: 'HTML, uncompressed', unit: 'KB', max: 545 },
  payload: { label: '__NUXT_DATA__, uncompressed', unit: 'KB', max: 199 },
  scriptCount: { label: 'Linked scripts', unit: 'files', max: 55 },
  scripts: { label: 'Linked scripts, gzip', unit: 'KB', max: 434 },
}

const attribute = (tag, name) =>
  tag.match(new RegExp(`\\s${name}="([^"]*)"`))?.[1]

/** Paths of the scripts the page links, once each. A preloaded script that also has its `<script src>` counts once. */
export const findLinkedScripts = html =>
  [
    ...new Set([
      ...[...html.matchAll(/<script\b[^>]*>/gi)].map(([tag]) =>
        attribute(tag, 'src')
      ),
      ...[...html.matchAll(/<link\b[^>]*>/gi)]
        .filter(([tag]) => attribute(tag, 'rel') === 'modulepreload')
        .map(([tag]) => attribute(tag, 'href')),
    ]),
  ].filter(Boolean)

/** Values of the page, in the units of the budgets. `readScript` returns the content of a linked script. */
export const measureProductPage = (html, readScript) => {
  const payload = html.match(
    /<script\b[^>]*\sid="__NUXT_DATA__"[^>]*>(.*?)<\/script\b[^>]*>/is
  )?.[1]
  const scripts = findLinkedScripts(html)
  // Without them, the budgets would pass while measuring nothing.
  if (!payload) throw new Error('No __NUXT_DATA__ in the HTML of the page')
  if (!scripts.length) throw new Error('No script linked in the HTML')
  return {
    html: Buffer.byteLength(html) / KB,
    payload: Buffer.byteLength(payload) / KB,
    scriptCount: scripts.length,
    scripts:
      scripts.reduce(
        (total, path) =>
          total + gzipSync(readScript(path), { level: 9 }).length,
        0
      ) / KB,
  }
}

const format = (value, unit) =>
  `${unit === 'KB' ? value.toFixed(1) : value} ${unit}`

/** `{ report, errors }`: one line per budget, and one error per exceeded budget. */
export const checkProductPageWeight = (
  measures,
  budgets = PRODUCT_PAGE_BUDGETS
) => {
  const lines = Object.entries(budgets).map(([key, { label, unit, max }]) => ({
    exceeded: measures[key] > max,
    text: `${label}: ${format(measures[key], unit)} (budget ${max} ${unit})`,
  }))
  return {
    report: lines.map(({ text }) => text),
    errors: lines
      .filter(({ exceeded }) => exceeded)
      .map(
        ({ text }) =>
          `Product page over budget. ${text}. Remove what the change adds to the page; if it is wanted, raise the ` +
          'budget in scripts/check-product-page-weight.mjs (frontend/AGENTS.md, "Weight of a product page").'
      ),
  }
}
