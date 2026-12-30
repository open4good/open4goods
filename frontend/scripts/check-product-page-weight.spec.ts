import { randomBytes } from 'node:crypto'
import { describe, expect, it } from 'vitest'

import {
  checkProductPageWeight,
  findLinkedScripts,
  measureProductPage,
} from './check-product-page-weight.mjs'

const PAGE = [
  '<head><link rel="modulepreload" as="script" crossorigin href="/_nuxt/entry.js">',
  '<link rel="modulepreload" as="script" crossorigin href="/_nuxt/page.js">',
  '<link rel="stylesheet" href="/_nuxt/styles.css">',
  '<script type="module" src="/_nuxt/entry.js" crossorigin></script></head>',
  '<body>é<script type="application/json" data-nuxt-data="nuxt-app" id="__NUXT_DATA__">["é"]</script></body>',
].join('')

/** Random bytes do not compress: a script of 2 KB weighs 2 KB gzip, plus the gzip header. */
const readScript = () => randomBytes(2048)

const budgets = (max: number) => ({
  html: { label: 'HTML', unit: 'KB', max },
  payload: { label: 'Data', unit: 'KB', max },
  scriptCount: { label: 'Scripts', unit: 'files', max },
  scripts: { label: 'Scripts, gzip', unit: 'KB', max },
})

describe('check-product-page-weight', () => {
  it('counts a script both preloaded and run once, and no stylesheet', () => {
    expect(findLinkedScripts(PAGE)).toEqual([
      '/_nuxt/entry.js',
      '/_nuxt/page.js',
    ])
  })

  it('reads tags whatever their case, as a browser does', () => {
    const page =
      '<SCRIPT src="/_nuxt/entry.js"></SCRIPT><LINK rel="modulepreload" href="/_nuxt/page.js">' +
      '<SCRIPT type="application/json" id="__NUXT_DATA__">[1]</SCRIPT >'
    expect(findLinkedScripts(page)).toEqual([
      '/_nuxt/entry.js',
      '/_nuxt/page.js',
    ])
    expect(measureProductPage(page, readScript).payload).toBe(3 / 1024)
  })

  it('measures the HTML and its data in bytes, and the scripts compressed', () => {
    const measures = measureProductPage(PAGE, readScript)
    expect(measures.html).toBe(Buffer.byteLength(PAGE) / 1024)
    expect(measures.payload).toBe(6 / 1024)
    expect(measures.scriptCount).toBe(2)
    expect(measures.scripts).toBeGreaterThan(4)
    expect(measures.scripts).toBeLessThan(4.1)
  })

  it('fails on each exceeded budget, with the value, the budget and what to do', () => {
    const measures = { html: 12.34, payload: 5, scriptCount: 11, scripts: 10 }
    const { report, errors } = checkProductPageWeight(measures, budgets(10))
    expect(report).toHaveLength(4)
    expect(errors).toEqual([
      expect.stringContaining('HTML: 12.3 KB (budget 10 KB)'),
      expect.stringContaining('Scripts: 11 files (budget 10 files)'),
    ])
    for (const error of errors) {
      expect(error).toContain('raise the budget in scripts/check-product')
      expect(error).toContain('frontend/AGENTS.md')
    }
    expect(checkProductPageWeight(measures, budgets(20)).errors).toEqual([])
  })

  it('refuses a page without data or script: the budgets would measure nothing', () => {
    expect(() => measureProductPage('<html></html>', readScript)).toThrow(
      'No __NUXT_DATA__'
    )
    expect(() =>
      measureProductPage(
        '<script id="x"></script><script type="a" id="__NUXT_DATA__">[1]</script>',
        readScript
      )
    ).toThrow('No script linked')
  })
})
