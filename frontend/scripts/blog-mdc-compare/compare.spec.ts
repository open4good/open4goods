// @vitest-environment node
import { describe, expect, it } from 'vitest'
import {
  compareSnapshots,
  firstTextDifference,
  orderSlugs,
  pixelDifference,
  PRIORITY_SLUG,
  worstSeverity,
  type ArticleSnapshot,
} from './compare'
import { renderReport } from './report'

const base: ArticleSnapshot = {
  status: 200,
  text: 'Choisir sa TV. Mesurez le recul.',
  headings: [{ level: 2, id: 'recul', text: 'Le recul' }],
  links: ['/blog/autre', 'https://nudger.fr/tv'],
  headingAnchors: 0,
  images: [{ src: '/images/blog/a/x.png', alt: 'Salon', loaded: true }],
  widgets: [{ name: 'tv-size-calculator', empty: false }],
}
const kinds = (off: ArticleSnapshot, on: ArticleSnapshot) =>
  compareSnapshots(off, on).map(d => `${d.kind}:${d.severity}`)

describe('compareSnapshots', () => {
  it('finds no difference between identical renders', () => {
    expect(compareSnapshots(base, structuredClone(base))).toEqual([])
  })

  it('blocks on text, anchor, link, image alt and status changes', () => {
    expect(
      kinds(base, {
        ...base,
        status: 404,
        text: 'Choisir sa TV. Mesurez votre recul.',
        headings: [{ level: 2, id: 'le-recul', text: 'Le recul' }],
        links: ['/blog/autre', 'https://nudger.fr/tv/'],
        images: [{ src: '/images/blog/a/x.png', alt: '', loaded: true }],
      })
    ).toEqual([
      'status:bloquant',
      'text:bloquant',
      'anchors:bloquant',
      'links:bloquant',
      'images:bloquant',
    ])
  })

  it('blocks on a missing widget or one emptied by the MDC chain only', () => {
    expect(kinds(base, { ...base, widgets: [] })).toEqual(['widgets:bloquant'])
    expect(
      kinds(base, {
        ...base,
        widgets: [{ name: 'tv-size-calculator', empty: true }],
      })
    ).toEqual(['empty-widget:bloquant'])
  })

  it('expects an MDC block printed raw by the flag-off chain only', () => {
    expect(
      kinds(
        {
          ...base,
          text: 'Mesurez le recul. ::nudger-assistant ::',
          headings: [
            ...base.headings,
            { level: 2, id: '', text: '::bar-chart' },
          ],
        },
        { ...base, text: 'Mesurez le recul.' }
      )
    ).toEqual(['text:attendu'])
  })

  it('still blocks on a text change after an MDC block printed raw', () => {
    expect(
      kinds(
        { ...base, text: 'A ::nudger-assistant :: B C' },
        { ...base, text: 'A B D' }
      )
    ).toEqual(['text:bloquant'])
  })

  it('reports a widget empty on both sides as expected', () => {
    const empty = { ...base, widgets: [{ name: 'product-grid', empty: true }] }
    expect(kinds(empty, structuredClone(empty))).toEqual([
      'empty-widget:attendu',
    ])
  })

  it('ignores useId() suffixes and reports heading self-links as expected', () => {
    const calc = (id: string): ArticleSnapshot => ({
      ...base,
      headings: [{ level: 3, id, text: 'Calculateur' }],
    })
    expect(
      kinds(calc('tv-size-title-v-0-1-4'), calc('tv-size-title-v-0-1-0-0'))
    ).toEqual([])
    expect(kinds(base, { ...base, headingAnchors: 1 })).toEqual([
      'heading-anchors:attendu',
    ])
  })

  it('blocks on an outline change, expects an image served by /_ipx/', () => {
    expect(
      kinds(base, {
        ...base,
        headings: [{ level: 3, id: 'recul', text: 'Le recul' }],
      })
    ).toEqual(['headings:bloquant'])
    expect(
      kinds(base, {
        ...base,
        images: [
          { src: '/_ipx/_/images/blog/a/x.png', alt: 'Salon', loaded: true },
        ],
      })
    ).toEqual(['images:attendu'])
    expect(
      kinds(base, {
        ...base,
        images: [{ src: '/images/blog/a/x.png', alt: 'Salon', loaded: false }],
      })
    ).toEqual(['image-not-displayed:bloquant'])
  })

  it('names the URL requested for an image not displayed', () => {
    const lost = (currentSrc?: string) =>
      compareSnapshots(base, {
        ...base,
        images: [
          {
            src: '/_ipx/f_png&s_1536x864/images/blog/a/x.png',
            currentSrc,
            alt: 'Salon',
            loaded: false,
          },
        ],
      }).find(d => d.kind === 'image-not-displayed')?.detail
    expect(lost('http://h/_ipx/f_avif&s_768x432/images/blog/a/x.png')).toBe(
      'not displayed with the flag on only: /images/blog/a/x.png (http://h/_ipx/f_avif&s_768x432/images/blog/a/x.png)'
    )
    expect(lost('')).toBe(
      'not displayed with the flag on only: /images/blog/a/x.png (never requested)'
    )
  })

  it('blocks on links in another order', () => {
    expect(
      compareSnapshots(base, { ...base, links: [...base.links].reverse() })[0]
        ?.detail
    ).toBe('same items, different order')
  })
})

describe('helpers', () => {
  it('puts the priority article first, the others in order', () => {
    expect(orderSlugs(['b', PRIORITY_SLUG, 'a'])).toEqual([
      PRIORITY_SLUG,
      'a',
      'b',
    ])
  })

  it('locates the first text difference', () => {
    expect(firstTextDifference('abcdef', 'abcXef', 1)).toEqual({
      index: 3,
      off: 'cd',
      on: 'cX',
    })
  })

  it('keeps pixel differences above the threshold as cosmetic', () => {
    expect(pixelDifference(0.0005, { off: 10, on: 10 }, 0.001)).toBeNull()
    expect(pixelDifference(0.0005, { off: 10, on: 12 }, 0.001)?.severity).toBe(
      'cosmétique'
    )
    expect(worstSeverity([])).toBeNull()
  })

  it('renders the verdict of each article in the given order', () => {
    const md = renderReport(
      [
        {
          slug: PRIORITY_SLUG,
          viewports: [
            { viewport: 'desktop', differences: [], screenshots: [] },
          ],
        },
        { slug: 'b', viewports: [], error: 'timeout | load' },
      ],
      { off: 'http://off', on: 'http://on', date: '2026-12-01' }
    )
    expect(md.indexOf(`## ${PRIORITY_SLUG} : identique`)).toBeLessThan(
      md.indexOf('## b : erreur')
    )
    expect(md).toContain('ERREUR : timeout \\| load')
  })
})
