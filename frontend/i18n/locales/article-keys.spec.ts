import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'

import enUS from './en-US.json'
import frFR from './fr-FR.json'

// The blog and buying-guide renderers call literal keys; a key missing from a
// locale renders raw on the page (GOU-3135: blog.article.productWidget.title).
const SOURCES = [
  '../../app/components/domains/blog/TheArticle.vue',
  '../../app/components/docs/BuyingGuideRenderer.vue',
  '../../app/pages/blog/[slug].vue',
  '../../app/components/content/ContentBarChart.vue',
  '../../app/components/content/ContentFigure.vue',
]

const collectKeys = (relativePath: string): string[] => {
  const source = readFileSync(
    fileURLToPath(new URL(relativePath, import.meta.url)),
    'utf-8'
  )
  const keys = [...source.matchAll(/\bt\(\s*['"]([\w.]+)['"]/g)].map(
    match => match[1] as string
  )
  return [...new Set(keys)]
}

const resolve = (messages: unknown, key: string): unknown =>
  key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        node && typeof node === 'object'
          ? (node as Record<string, unknown>)[part]
          : undefined,
      messages
    )

describe('article i18n keys', () => {
  it.each(SOURCES)('%s only calls keys present in both locales', path => {
    const keys = collectKeys(path)
    expect(keys.length).toBeGreaterThan(0)

    for (const [locale, messages] of [
      ['fr-FR', frFR],
      ['en-US', enUS],
    ] as const) {
      const missing = keys.filter(
        key => typeof resolve(messages, key) !== 'string'
      )
      expect(missing, locale).toEqual([])
    }
  })
})
