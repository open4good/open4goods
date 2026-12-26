import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

import { describe, expect, it, vi } from 'vitest'

import {
  BLOG_DIR,
  CATEGORIES_DIR,
  compare,
  ENDPOINT,
  GUIDES_DIR,
  INDEXNOW_KEY,
  livePages,
  SITE,
  submit,
  VERTICALS_DIR,
  yamlScalar,
} from './indexnow.mjs'

const vertical = (enabled: boolean) => `id: "tv" # comment
enabled: ${enabled}
i18n:
  fr:
    url:
      prefix: "x"
    verticalHomeUrl: "televiseurs"
  en:
    verticalHomeUrl: "tvs"
`

const post = (fields: string) =>
  `---\ntitle: "OLED : quelle dalle ?"\n${fields}\n---\n\ndraft: true\n`

const pages = (files: Record<string, string>) =>
  livePages(Object.keys(files), path => files[path] as string)

const FILES = {
  [`${BLOG_DIR}/live.md`]: post('date: 2026-11-01\nupdatedAt: "2026-12-02"'),
  [`${BLOG_DIR}/dated.md`]: post('draft: false\ndate: 2026-11-01'),
  [`${BLOG_DIR}/draft.md`]: post('draft: true'),
  [`${BLOG_DIR}/unpublished.md`]: post('published: false'),
  [`${BLOG_DIR}/cover.webp`]: '',
  [`${GUIDES_DIR}/tv/guide.md`]: post('updatedAt: 2026-12-02'),
  [`${GUIDES_DIR}/tv/hidden.md`]: post('noindex: true'),
  [`${GUIDES_DIR}/tv/de/ratgeber.md`]: post('updatedAt: 2026-12-02'),
  [`${GUIDES_DIR}/default/general.md`]: post('date: 2026-12-02'),
  [`${CATEGORIES_DIR}/tv/tv_oled.yml`]:
    'id: "tv_oled"\nslug:\n  en: "oled-tv"\n  fr: "televiseur-oled"\n',
}

describe('indexnow', () => {
  it('reads a nested scalar, not its namesakes', () => {
    const yaml = vertical(true)
    expect(yamlScalar(yaml, ['id'])).toBe('tv')
    expect(yamlScalar(yaml, ['i18n', 'fr', 'verticalHomeUrl'])).toBe(
      'televiseurs'
    )
    expect(yamlScalar(yaml, ['verticalHomeUrl'])).toBeNull()
    expect(yamlScalar(null, ['id'])).toBeNull()
  })

  it('lists the live pages with the date of their last significant change', () => {
    expect(
      Object.fromEntries(
        pages({ ...FILES, [`${VERTICALS_DIR}/tv.yml`]: vertical(true) })
      )
    ).toEqual({
      [`${SITE}/televiseurs`]: null,
      [`${SITE}/televiseurs/ecoscore`]: null,
      [`${SITE}/televiseurs/televiseur-oled`]: null,
      [`${SITE}/televiseurs/guide`]: '2026-12-02',
      [`${SITE}/guides/general`]: '2026-12-02',
      [`${SITE}/blog/live`]: '2026-12-02',
      [`${SITE}/blog/dated`]: '2026-11-01',
    })
  })

  it('adds the guides and subcategories of a vertical that is enabled', () => {
    const before = pages({
      ...FILES,
      [`${VERTICALS_DIR}/tv.yml`]: vertical(false),
    })
    const after = pages({
      ...FILES,
      [`${VERTICALS_DIR}/tv.yml`]: vertical(true),
    })
    expect(compare(before, after, '2026-12-01')).toEqual({
      added: [
        `${SITE}/televiseurs`,
        `${SITE}/televiseurs/ecoscore`,
        `${SITE}/televiseurs/televiseur-oled`,
        `${SITE}/televiseurs/guide`,
      ],
      updated: [],
      removed: [],
    })
  })

  it('keeps recent updates only', () => {
    const before = new Map([
      ['same', '2026-12-04'],
      ['recent', '2026-11-01'],
      ['same-day', '2026-11-01'],
      ['redated', '2026-11-01'],
      ['undated', null],
      ['gone', '2026-11-01'],
    ])
    const after = new Map([
      ['same', '2026-12-04'],
      ['recent', '2026-12-04T09:00:00Z'],
      ['same-day', '2026-12-03'],
      ['redated', '2026-01-13'],
      ['undated', null],
      ['new', '2025-08-01'],
    ])
    expect(compare(before, after, '2026-12-03')).toEqual({
      added: ['new'],
      updated: ['recent', 'same-day'],
      removed: ['gone'],
    })
  })

  it('serves the key file at the root of the site', () => {
    const file = fileURLToPath(
      new URL(`../app/public/${INDEXNOW_KEY}.txt`, import.meta.url)
    )
    expect(readFileSync(file, 'utf-8').trim()).toBe(INDEXNOW_KEY)
    expect(INDEXNOW_KEY).toMatch(/^[a-zA-Z0-9-]{8,128}$/)
  })

  it.each([200, 202])('sends the URLs, HTTP %i is a success', async status => {
    const request = vi
      .fn()
      .mockResolvedValueOnce(new Response(`${INDEXNOW_KEY}\n`))
      .mockResolvedValueOnce(new Response(null, { status }))
    await expect(submit([`${SITE}/blog/live`], request)).resolves.toBe(status)
    const [url, init] = request.mock.calls[1]!
    expect(url).toBe(ENDPOINT)
    expect(JSON.parse(init.body)).toEqual({
      host: 'nudger.fr',
      key: INDEXNOW_KEY,
      keyLocation: `${SITE}/${INDEXNOW_KEY}.txt`,
      urlList: [`${SITE}/blog/live`],
    })
  })

  it('sends nothing when the key file is not served', async () => {
    const request = vi.fn().mockResolvedValue(new Response('<!DOCTYPE html>'))
    await expect(submit(['x'], request)).rejects.toThrow('nothing sent')
    expect(request).toHaveBeenCalledTimes(1)
  })

  it('reports a refusal', async () => {
    const request = vi
      .fn()
      .mockResolvedValueOnce(new Response(INDEXNOW_KEY))
      .mockResolvedValueOnce(new Response(null, { status: 429 }))
    await expect(submit(['x'], request)).rejects.toThrow('HTTP 429')
  })
})
