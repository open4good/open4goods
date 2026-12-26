import { existsSync, readFileSync, readdirSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'
import { parse } from 'yaml'

import { validateCategoryHubDoc, type CategoryHubDoc } from './category-hub'

// Every hub file Growth writes is checked here (format: content/category-hubs/README.md).
const HUBS_DIR = resolve(__dirname, '../../content/category-hubs')
const VERTICALS_DIR = resolve(
  __dirname,
  '../../../verticals/src/main/resources/verticals'
)
const CATEGORIES_DIR = resolve(
  __dirname,
  '../../../verticals/src/main/resources/categories'
)

// Slugs in the language of the hub file and ids of the sub-categories of a vertical.
const subCategoryReferences = (
  verticalId: string,
  language: string
): Set<string> => {
  const dir = resolve(CATEGORIES_DIR, verticalId)
  if (!existsSync(dir)) {
    return new Set()
  }
  return new Set(
    readdirSync(dir)
      .filter(file => file.endsWith('.yml'))
      .flatMap(file => {
        const category = parse(readFileSync(resolve(dir, file), 'utf8')) as {
          id?: string
          slug?: Record<string, string>
        }
        return [category.id, category.slug?.[language]].filter(
          (value): value is string => Boolean(value)
        )
      })
  )
}

const hubFiles = readdirSync(HUBS_DIR).filter(file => file.endsWith('.yml'))

describe('content/category-hubs', () => {
  it.each(['fr', 'de'])('publishes the 7 hubs in %s (GOU-4605)', language => {
    const published = hubFiles
      .map(file => parse(readFileSync(resolve(HUBS_DIR, file), 'utf8')))
      .filter(
        doc => doc.published === true && (doc.language ?? 'fr') === language
      )
      .map(doc => doc.verticalId)
    expect(published.sort()).toEqual([
      'air-conditioner',
      'dishwasher',
      'oven',
      'refrigerator',
      'smartphones',
      'tv',
      'washing-machine',
    ])
  })

  it.each(hubFiles)('%s is a valid hub file', file => {
    const doc = parse(
      readFileSync(resolve(HUBS_DIR, file), 'utf8')
    ) as CategoryHubDoc

    const language = doc.language ?? 'fr'
    expect(file).toBe(
      language === 'fr'
        ? `${doc.verticalId}.yml`
        : `${doc.verticalId}.${language}.yml`
    )
    expect(existsSync(resolve(VERTICALS_DIR, `${doc.verticalId}.yml`))).toBe(
      true
    )
    expect(['fr', 'en', 'de']).toContain(language)
    expect(typeof (doc.published ?? false)).toBe('boolean')
    expect(validateCategoryHubDoc(doc)).toEqual([])
    // A link to a missing sub-category would silently disappear from the block.
    const references = subCategoryReferences(doc.verticalId, language)
    for (const subCategory of doc.subCategories ?? []) {
      expect(references, subCategory).toContain(subCategory)
    }
  })
})
