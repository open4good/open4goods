// @vitest-environment node
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterAll, describe, expect, it } from 'vitest'

import {
  checkSource,
  findWidgets,
  loadVerticals,
} from './check-guide-widgets.mjs'

const resources = mkdtempSync(join(tmpdir(), 'guide-widgets-'))
mkdirSync(join(resources, 'verticals'))
mkdirSync(join(resources, 'categories', 'dishwasher'), { recursive: true })
writeFileSync(
  join(resources, 'verticals', 'dishwasher.yml'),
  [
    'id: dishwasher',
    'nudgeToolConfig:',
    '  subsets:',
    '    - id: "nudge_only"',
    'subsets:',
    '- id: "capacity_small"',
    '  group: "capacity"',
  ].join('\n')
)
writeFileSync(join(resources, 'verticals', '_default.yml'), 'subsets: []\n')
writeFileSync(
  join(resources, 'categories', 'dishwasher', 'dishwasher_45.yml'),
  'id: "dishwasher_45"\n'
)

afterAll(() => rmSync(resources, { recursive: true, force: true }))

const article = (attributes: string) =>
  [
    '---',
    'title: "Test"',
    '---',
    '',
    'Intro :',
    '',
    `::guide-product-grid{${attributes}}`,
    '::',
  ].join('\n')

describe('check-guide-widgets', () => {
  const verticals = loadVerticals(resources)

  it('loads sub-category and top-level subset ids only', () => {
    expect([...verticals.keys()]).toEqual(['dishwasher'])
    expect([...verticals.get('dishwasher')!].sort()).toEqual([
      'capacity_small',
      'dishwasher_45',
    ])
  })

  it('finds widgets with their 1-based line', () => {
    expect(findWidgets(article('vertical="dishwasher" top="3"'))).toEqual([
      { line: 7, vertical: 'dishwasher', subcategory: undefined },
    ])
  })

  it('accepts a sub-category, a subset or no subcategory', () => {
    for (const attributes of [
      'vertical="dishwasher" subcategory="dishwasher_45" top="3"',
      'vertical="dishwasher" subcategory="capacity_small" top="3"',
      'vertical="dishwasher" top="3"',
    ]) {
      expect(checkSource(article(attributes), 'a.md', verticals)).toEqual([])
    }
  })

  it('reports unknown ids as file:line', () => {
    expect(
      checkSource(
        article('vertical="dishwasher" subcategory="capacity_bidon"'),
        'a.md',
        verticals
      )
    ).toEqual([
      expect.stringMatching(/^a\.md:7 unknown subcategory "capacity_bidon"/),
    ])
    expect(
      checkSource(article('vertical="nudge_only" top="3"'), 'b.md', verticals)
    ).toEqual(['b.md:7 unknown vertical "nudge_only"'])
    expect(
      checkSource(
        article('vertical="dishwasher" subcategory="nudge_only"'),
        'c.md',
        verticals
      )
    ).toHaveLength(1)
  })
})
