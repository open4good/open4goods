// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { evaluateChecks, type PageObservation } from './checks'
import { slugify } from './report'

const ok: PageObservation = {
  status: 200,
  title: 'Guide TV',
  h1: 'Guide TV',
  scrollWidth: 390,
  innerWidth: 390,
  viewportWidth: 390,
  widestElement: null,
  widgets: [{ name: 'guide-product-grid', empty: false, text: 'TV' }],
  errorPageDetected: false,
  pageErrors: [],
  consoleErrors: [],
}
const failing = (obs: PageObservation) =>
  evaluateChecks(obs)
    .filter(c => !c.pass)
    .map(c => c.name)

describe('content review checks', () => {
  it('passes a healthy page', () => {
    expect(failing(ok)).toEqual([])
  })
  it('flags a 404 status and error page content after hydration', () => {
    expect(failing({ ...ok, status: 404 })).toContain('http-status')
    expect(
      failing({
        ...ok,
        title: 'Nous ne trouvons pas cette page',
        h1: 'Page introuvable',
      })
    ).toContain('error-page-after-hydration')
    expect(failing({ ...ok, errorPageDetected: true })).toContain(
      'error-page-after-hydration'
    )
  })
  it('flags mobile overflow with the widest element', () => {
    const res = evaluateChecks({
      ...ok,
      scrollWidth: 500,
      widestElement: 'table.x',
    })
    const c = res.find(r => r.name === 'mobile-overflow')!
    expect(c.pass).toBe(false)
    expect(c.detail).toContain('table.x')
  })
  it('flags mobile overflow when the layout viewport grew with the content', () => {
    // isMobile: innerWidth follows scrollWidth (prod article, 29/11).
    const res = evaluateChecks({
      ...ok,
      scrollWidth: 411,
      innerWidth: 411,
      viewportWidth: 390,
      widestElement: 'header.v-toolbar (right=411)',
    })
    const c = res.find(r => r.name === 'mobile-overflow')!
    expect(c.pass).toBe(false)
    expect(c.detail).toContain('header.v-toolbar')
  })
  it('flags an empty widget', () => {
    expect(
      failing({
        ...ok,
        widgets: [
          {
            name: 'guide-product-grid',
            empty: true,
            text: 'Aucun produit à afficher',
          },
        ],
      })
    ).toEqual(['empty-widget'])
  })
  it('separates hydration warnings from other console errors', () => {
    expect(
      failing({
        ...ok,
        consoleErrors: ['Hydration completed but contains mismatches'],
      })
    ).toEqual(['hydration-warnings'])
    expect(failing({ ...ok, consoleErrors: ['boom'] })).toEqual([
      'console-errors',
    ])
    expect(failing({ ...ok, pageErrors: ['TypeError'] })).toEqual([
      'page-errors',
    ])
  })
  it('slugifies URLs', () => {
    expect(slugify('https://nudger.fr/blog/Mon-Article/?a=1')).toBe(
      'nudger-fr-blog-mon-article'
    )
  })
})
