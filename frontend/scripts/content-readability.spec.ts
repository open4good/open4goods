// @vitest-environment node
import { describe, expect, it } from 'vitest'

import {
  exceededThresholds,
  measureMarkdown,
  stripFrontMatter,
} from './content-readability.mjs'

const thresholds = {
  maxParagraphWords: 10,
  maxWordsBetweenHeadings: 300,
  minWordsPerVisual: null,
  maxWordsPerVisual: 400,
  maxTableColumns: 5,
}

describe('measureMarkdown', () => {
  it('measures a long paragraph and ignores the front matter', () => {
    const source = [
      '---',
      'title: "Un titre qui ne compte pas"',
      '---',
      '',
      'un deux trois quatre cinq six sept huit neuf dix onze douze.',
      '',
      'court paragraphe ici.',
    ].join('\n')
    const m = measureMarkdown(source, thresholds)
    expect(stripFrontMatter(source).startsWith('\nun deux')).toBe(true)
    expect(m.words).toBe(15)
    expect(m.paragraphs).toEqual({
      count: 2,
      maxWords: 12,
      medianWords: 7.5,
      overThreshold: 1,
    })
    expect(exceededThresholds(m, thresholds)).toContain('paragraphs')
  })

  it('counts a 6-column table as one visual', () => {
    const source = [
      '| a | b | c | d | e | f |',
      '|---|---|---|---|---|---|',
      '| 1 | 2 | 3 | 4 | 5 | 6 |',
    ].join('\n')
    const m = measureMarkdown(source, thresholds)
    expect(m.visuals).toEqual({ tables: 1, images: 0, widgets: 0, total: 1 })
    expect(m.maxTableColumns).toBe(6)
    expect(m.paragraphs.count).toBe(0)
    expect(exceededThresholds(m, thresholds)).toContain('tableColumns')
  })

  it('counts MDC widgets and images, and splits sections on h2/h3', () => {
    const source = [
      'intro de trois mots',
      '',
      '## Premier',
      '',
      'a b c d',
      '',
      '::guide-product-grid{vertical="tv" top="3"}',
      '::',
      '',
      '### Second',
      '',
      '![alt](/x.png)',
    ].join('\n')
    const m = measureMarkdown(source, thresholds)
    expect(m.visuals).toEqual({ tables: 0, images: 1, widgets: 1, total: 2 })
    expect(m.maxWordsBetweenHeadings).toBe(4)
    expect(m.words).toBe(10)
    expect(m.wordsPerVisual).toBe(5)
  })

  it('excludes fenced and inline code from the words', () => {
    const source = [
      'mot `code inline` fin',
      '',
      '```js',
      'const a = 1',
      '```',
    ].join('\n')
    const m = measureMarkdown(source, thresholds)
    expect(m.words).toBe(2)
    expect(m.paragraphs.count).toBe(1)
  })
})
