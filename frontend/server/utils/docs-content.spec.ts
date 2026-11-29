import { beforeEach, describe, expect, it, vi } from 'vitest'

import { findDocsContentByPath, normalizeDocsContentPath } from './docs-content'

const queryCollectionMock = vi.hoisted(() => vi.fn())

vi.mock('@nuxt/content/server', () => ({
  queryCollection: queryCollectionMock,
}))

const fakeEvent = {} as Parameters<typeof findDocsContentByPath>[0]

/** Stubs `queryCollection(event, 'docs').where(...).first()` with the given row. */
const stubFirst = (row: unknown) => {
  const where = vi.fn(() => ({ first: vi.fn(async () => row) }))
  queryCollectionMock.mockReturnValue({ where })
  return where
}

describe('docs-content', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  describe('normalizeDocsContentPath', () => {
    it('accepts guide and docs collection paths', () => {
      expect(
        normalizeDocsContentPath('/guides/tv/oled-qled-ou-led-quelle-dalle')
      ).toBe('/guides/tv/oled-qled-ou-led-quelle-dalle')
      expect(normalizeDocsContentPath(' /docs/fr/guides/product-embed ')).toBe(
        '/docs/fr/guides/product-embed'
      )
    })

    it('rejects anything that is not a docs or guides path', () => {
      expect(normalizeDocsContentPath(undefined)).toBeNull()
      expect(normalizeDocsContentPath(['/guides/tv/a'])).toBeNull()
      expect(normalizeDocsContentPath('')).toBeNull()
      expect(normalizeDocsContentPath('/blog/fr/some-post')).toBeNull()
      expect(normalizeDocsContentPath('guides/tv/a')).toBeNull()
      expect(normalizeDocsContentPath('/guides/../blog/fr/a')).toBeNull()
      expect(normalizeDocsContentPath('/guides/tv/a?x=1')).toBeNull()
      expect(normalizeDocsContentPath("/guides/tv/a' OR 1=1")).toBeNull()
    })
  })

  describe('findDocsContentByPath', () => {
    it('returns the document of the docs collection at this path', async () => {
      const row = {
        path: '/guides/tv/a',
        title: 'A',
        body: { type: 'minimark' },
      }
      const where = stubFirst(row)

      await expect(
        findDocsContentByPath(fakeEvent, '/guides/tv/a')
      ).resolves.toEqual(row)
      expect(queryCollectionMock).toHaveBeenCalledWith(fakeEvent, 'docs')
      expect(where).toHaveBeenCalledWith('path', '=', '/guides/tv/a')
    })

    it('returns null when no document matches', async () => {
      stubFirst(null)

      await expect(
        findDocsContentByPath(fakeEvent, '/guides/tv/missing')
      ).resolves.toBeNull()
    })

    it('never serves an unpublished document', async () => {
      stubFirst({ path: '/guides/tv/a', published: false })

      await expect(
        findDocsContentByPath(fakeEvent, '/guides/tv/a')
      ).resolves.toBeNull()
    })

    it('does not serve a draft without the drafts flag', async () => {
      stubFirst({ path: '/guides/tv/a', draft: true })

      await expect(
        findDocsContentByPath(fakeEvent, '/guides/tv/a')
      ).resolves.toBeNull()
      await expect(
        findDocsContentByPath(fakeEvent, '/guides/tv/a', {
          includeDrafts: false,
        })
      ).resolves.toBeNull()
    })

    it('serves a draft with the drafts flag, for review', async () => {
      const row = { path: '/guides/tv/a', draft: true }
      stubFirst(row)

      await expect(
        findDocsContentByPath(fakeEvent, '/guides/tv/a', {
          includeDrafts: true,
        })
      ).resolves.toEqual(row)
    })

    it('never serves an unpublished document, even with the drafts flag', async () => {
      stubFirst({ path: '/guides/tv/a', published: false, draft: true })

      await expect(
        findDocsContentByPath(fakeEvent, '/guides/tv/a', {
          includeDrafts: true,
        })
      ).resolves.toBeNull()
    })
  })
})
