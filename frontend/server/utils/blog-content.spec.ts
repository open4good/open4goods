import { existsSync, readFileSync, readdirSync, realpathSync } from 'node:fs'
import { resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  blogDocumentToc,
  type BlogDocumentBody,
} from '~~/shared/utils/blog-document'
import { applyBlogHeadingAnchors } from '~~/shared/utils/blog-heading-anchors'
import { configureEditionHosts } from '~~/shared/utils/editions'

import {
  blogDocToSitemapUrl,
  findBlogDocBySlug,
  listBlogDocs,
  toBlogArticleDto,
  toBlogPostDto,
  toBlogTagDtos,
  type BlogContentDoc,
} from './blog-content'

const queryCollectionMock = vi.hoisted(() => vi.fn())

vi.mock('@nuxt/content/server', () => ({
  queryCollection: queryCollectionMock,
}))

const doc = (overrides: Partial<BlogContentDoc>): BlogContentDoc => ({
  path: '/blog/fr/some-post',
  title: 'Some post',
  description: 'A description',
  author: 'o4g',
  language: 'fr',
  tags: ['ESG'],
  date: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-02T00:00:00Z',
  draft: false,
  published: true,
  rawbody: '---\ntitle: x\n---\nHello',
  ...overrides,
})

const eventOf = (host: string) =>
  ({ node: { req: { headers: { host } } } }) as Parameters<
    typeof listBlogDocs
  >[0]
const fakeEvent = eventOf('nudger.fr')

describe('blog-content', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  describe('listBlogDocs', () => {
    it('drops drafts and unpublished posts, sorted newest first', async () => {
      const all = vi
        .fn()
        .mockResolvedValue([
          doc({ path: '/blog/fr/oldest', date: '2025-01-01T00:00:00Z' }),
          doc({ path: '/blog/fr/draft', draft: true }),
          doc({ path: '/blog/fr/unpublished', published: false }),
          doc({ path: '/blog/fr/newest', date: '2026-06-01T00:00:00Z' }),
        ])
      queryCollectionMock.mockReturnValue({ all })

      const result = await listBlogDocs(fakeEvent)

      expect(result.map(d => d.path)).toEqual([
        '/blog/fr/newest',
        '/blog/fr/oldest',
      ])
      expect(queryCollectionMock).toHaveBeenCalledWith(fakeEvent, 'blog')
    })

    it('keeps the posts in the language of the edition of the host', async () => {
      configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT')
      queryCollectionMock.mockReturnValue({
        all: vi
          .fn()
          .mockResolvedValue([
            doc({ path: '/blog/fr/article' }),
            doc({ path: '/blog/de/artikel', language: 'de' }),
          ]),
      })
      const pathsOf = async (host: string) =>
        (await listBlogDocs(eventOf(host))).map(({ path }) => path)

      expect(await pathsOf('nudger.fr')).toEqual(['/blog/fr/article'])
      expect(await pathsOf('nudger.at')).toEqual(['/blog/de/artikel'])
      expect(
        await findBlogDocBySlug(eventOf('nudger.at'), 'article')
      ).toBeNull()
    })
  })

  describe('findBlogDocBySlug', () => {
    it('matches on the last path segment regardless of language prefix depth', async () => {
      const all = vi
        .fn()
        .mockResolvedValue([doc({ path: '/blog/fr/a-quoi-sert-l-esg' })])
      queryCollectionMock.mockReturnValue({ all })

      const found = await findBlogDocBySlug(fakeEvent, 'a-quoi-sert-l-esg')
      expect(found?.path).toBe('/blog/fr/a-quoi-sert-l-esg')

      const notFound = await findBlogDocBySlug(fakeEvent, 'does-not-exist')
      expect(notFound).toBeNull()
    })

    const draftAndUnpublished = () =>
      queryCollectionMock.mockReturnValue({
        all: vi
          .fn()
          .mockResolvedValue([
            doc({ path: '/blog/fr/en-relecture', draft: true }),
            doc({ path: '/blog/fr/retire', draft: true, published: false }),
          ]),
      })

    it('does not find a draft by default (prod: 404)', async () => {
      draftAndUnpublished()

      expect(await findBlogDocBySlug(fakeEvent, 'en-relecture')).toBeNull()
    })

    it('finds a draft with includeDrafts (beta review), never an unpublished post', async () => {
      draftAndUnpublished()

      const found = await findBlogDocBySlug(fakeEvent, 'en-relecture', {
        includeDrafts: true,
      })
      expect(found?.draft).toBe(true)
      expect(
        await findBlogDocBySlug(fakeEvent, 'retire', { includeDrafts: true })
      ).toBeNull()
    })

    it('keeps drafts out of listBlogDocs', async () => {
      draftAndUnpublished()

      expect(await listBlogDocs(fakeEvent)).toEqual([])
    })
  })

  describe('toBlogPostDto', () => {
    it('maps dates to epoch ms and slug to the url field, without a body', () => {
      const dto = toBlogPostDto(doc({ path: '/blog/fr/hello-world' }))

      expect(dto.url).toBe('hello-world')
      expect(dto.createdMs).toBe(Date.parse('2026-01-01T00:00:00Z'))
      expect(dto.modifiedMs).toBe(Date.parse('2026-01-02T00:00:00Z'))
      expect('body' in dto).toBe(false)
    })
  })

  describe('toBlogArticleDto', () => {
    it('keeps the metadata of toBlogPostDto and serves the parsed body', () => {
      const source = doc({
        path: '/blog/fr/taille-tv',
        rawbody: '---\ntitle: x\n---\nHello',
        body: {
          type: 'minimark',
          value: [
            ['p', {}, 'Hello'],
            ['nudger-assistant', {}],
            ['p', {}, ['img', { src: 'salon.jpg', alt: 'Salon' }]],
            ['p', {}, ['img', { src: '/images/a.png', alt: '' }]],
            ['p', {}, ['img', { src: 'https://cdn.example/b.png', alt: '' }]],
            ['figure', { src: 'four.jpg', alt: 'Four', caption: 'Un four' }],
          ],
          toc: { links: [{ id: 'un', depth: 2, text: 'Un' }] },
        },
      })

      const dto = toBlogArticleDto(source)
      const { document, ...documentMeta } = dto

      expect(documentMeta).toEqual(toBlogPostDto(source))
      expect('body' in dto).toBe(false)
      expect(document.body).toEqual({
        type: 'minimark',
        value: [
          ['p', {}, 'Hello'],
          ['nudger-assistant', {}],
          [
            'p',
            {},
            ['img', { src: '/images/blog/taille-tv/salon.jpg', alt: 'Salon' }],
          ],
          ['p', {}, ['img', { src: '/images/a.png', alt: '' }]],
          ['p', {}, ['img', { src: 'https://cdn.example/b.png', alt: '' }]],
          [
            'figure',
            {
              src: '/images/blog/taille-tv/four.jpg',
              alt: 'Four',
              caption: 'Un four',
            },
          ],
        ],
        toc: { links: [{ id: 'un', depth: 2, text: 'Un' }] },
      })
    })

    it('serves an empty body when the document has none', () => {
      expect(toBlogArticleDto(doc({})).document.body).toEqual({
        type: 'minimark',
        value: [],
      })
    })
  })

  describe('blogDocToSitemapUrl', () => {
    it('builds a /blog/<slug> loc regardless of the path prefix depth', () => {
      const url = blogDocToSitemapUrl(
        doc({
          path: '/blog/fr/a-quoi-sert-l-esg',
          updatedAt: '2026-03-01T00:00:00Z',
        })
      )
      expect(url).toEqual({
        loc: '/blog/a-quoi-sert-l-esg',
        lastmod: '2026-03-01T00:00:00Z',
      })
    })

    it('falls back to date when updatedAt is absent', () => {
      const url = blogDocToSitemapUrl(
        doc({ updatedAt: null, date: '2026-01-05T00:00:00Z' })
      )
      expect(url.lastmod).toBe('2026-01-05T00:00:00Z')
    })
  })

  describe('toBlogTagDtos', () => {
    it('counts tag occurrences across docs', () => {
      const result = toBlogTagDtos([
        doc({ tags: ['ESG', 'News'] }),
        doc({ tags: ['ESG'] }),
      ])

      expect(result).toEqual(
        expect.arrayContaining([
          { name: 'ESG', count: 2 },
          { name: 'News', count: 1 },
        ])
      )
    })
  })
})

/**
 * Guards GOU-407: a Markdown source file referencing an inline image by filename only (or by a
 * path that does not exist under public/images/blog/<slug>/) renders a broken `<img>` once served,
 * because the browser resolves it against the page URL instead of the image folder shipped with
 * the post.
 */
describe('blog content image coverage', () => {
  const contentDir = resolve(process.cwd(), 'content/blog/fr')
  const publicDir = resolve(process.cwd(), 'public')

  const markdownFiles = readdirSync(contentDir).filter(name =>
    name.endsWith('.md')
  )

  const extractInlineImageRefs = (rawbody: string): string[] => {
    const refs: string[] = []
    for (const match of rawbody.matchAll(/!\[[^\]]*\]\(([^)\s]+)\)/g)) {
      // The capture group is not optional: it is always set on a match.
      refs.push(match[1]!)
    }
    return refs
  }

  it('found the blog Markdown source files', () => {
    expect(markdownFiles.length).toBeGreaterThan(0)
  })

  it.each(markdownFiles)(
    'every inline/cover image of %s exists under public/images/blog/<slug>/',
    fileName => {
      const slug = fileName.replace(/\.md$/, '')
      const rawbody = readFileSync(resolve(contentDir, fileName), 'utf-8')

      const frontMatterImageMatch = rawbody.match(/^image:\s*(\S+)\s*$/m)
      const inlineRefs = extractInlineImageRefs(rawbody)
      const refs = frontMatterImageMatch
        ? [frontMatterImageMatch[1]!, ...inlineRefs]
        : inlineRefs

      for (const ref of refs) {
        if (/^https?:\/\//i.test(ref)) {
          continue
        }

        const rootRelativePath = ref.startsWith('/')
          ? ref
          : `/images/blog/${slug}/${ref}`

        expect(existsSync(resolve(publicDir, `.${rootRelativePath}`))).toBe(
          true
        )
      }
    }
  )
})

/**
 * GOU-3388: the headings get accent-free ids and a `toc` to match: `/blog/<slug>#<id>` links are
 * indexed and shared, so these ids are a public contract. The body is parsed as the build parses it: @nuxtjs/mdc and minimark of the installed @nuxt/content, remark-emoji added as
 * its markdown transformer does, then the `content:file:afterParse` pass of nuxt.config.ts.
 */
describe('heading anchors of the parsed body', () => {
  const contentDir = resolve(process.cwd(), 'content/blog/fr')
  const contentModules = resolve(
    realpathSync(resolve(process.cwd(), 'node_modules/@nuxt/content')),
    '../..'
  )
  const mdcModules = resolve(
    realpathSync(resolve(contentModules, '@nuxtjs/mdc')),
    '../..'
  )
  const load = (path: string) => import(pathToFileURL(path).href)

  const parseWithMdc = async (rawbody: string): Promise<BlogDocumentBody> => {
    const { parseMarkdown } = await load(
      resolve(contentModules, '@nuxtjs/mdc/dist/runtime/parser/index.js')
    )
    const { fromHast } = await load(
      resolve(contentModules, 'minimark/dist/hast.mjs')
    )
    const { default: remarkEmoji } = await load(
      resolve(mdcModules, 'remark-emoji/index.js')
    )
    const parsed = await parseMarkdown(rawbody, {
      remark: { plugins: { 'remark-emoji': { instance: remarkEmoji } } },
    })
    return { ...fromHast(parsed.body), toc: parsed.toc }
  }

  const headingIds = (body: BlogDocumentBody): string[] => {
    const ids: string[] = []
    const visit = (node: unknown) => {
      if (!Array.isArray(node)) {
        return
      }
      const [tag, props, ...children] = node as [
        string,
        Record<string, unknown>,
        ...unknown[],
      ]
      if (/^h[23]$/.test(tag)) {
        ids.push(String(props?.id ?? ''))
      }
      children.forEach(visit)
    }
    body.value.forEach(visit)
    return ids
  }

  const anchored = async (rawbody: string) => {
    const parsed = await parseWithMdc(rawbody)
    applyBlogHeadingAnchors(parsed)
    const { document } = toBlogArticleDto(doc({ rawbody, body: parsed }))
    return { body: document.body, ids: headingIds(document.body) }
  }

  const tricky = [
    '---',
    'title: x',
    '---',
    "## La résolution d'écran",
    '### 1. Pour les investisseurs',
    '## 📺 Une TV 55 pouces, c’est trop grand ?',
    '### Le `mode` _éco_ et la [consommation](https://example.org)',
    '## Choix',
    '### Choix',
    '## Choix',
    '#### Détail sans ancre',
  ].join('\n\n')

  it('parses with the real MDC slugger, which differs from the ids we publish', async () => {
    const ids = headingIds(await parseWithMdc(tricky))

    expect(ids).toContain('_1-pour-les-investisseurs')
    expect(ids).toContain('la-résolution-décran')
  })

  it('gives accented, apostrophe, leading-digit, emoji and duplicate headings an accent-free id', async () => {
    const { body, ids } = await anchored(tricky)

    expect(ids).toEqual([
      'la-resolution-d-ecran',
      '1-pour-les-investisseurs',
      'une-tv-55-pouces-c-est-trop-grand',
      'le-mode-eco-et-la-consommation',
      'choix',
      'choix-2',
      'choix-3',
    ])
    expect(blogDocumentToc(body).map(entry => entry.id)).toEqual([
      'la-resolution-d-ecran',
      'une-tv-55-pouces-c-est-trop-grand',
      'choix',
      'choix-3',
    ])
  })

  it('removes the MDC id of the headings that get no anchor', async () => {
    const parsed = await parseWithMdc(tricky)
    applyBlogHeadingAnchors(parsed)

    expect(JSON.stringify(parsed.value)).toContain(
      '["h4",{},"Détail sans ancre"]'
    )
  })

  const published = readdirSync(contentDir).filter(
    name =>
      name.endsWith('.md') &&
      !/^draft:\s*true\s*$/m.test(
        readFileSync(resolve(contentDir, name), 'utf-8')
      )
  )

  it.each(published)(
    '%s: every toc entry points to a heading id of the body',
    async fileName => {
      const { body, ids: all } = await anchored(
        readFileSync(resolve(contentDir, fileName), 'utf-8')
      )
      // A heading without text gets no id.
      const ids = all.filter(Boolean)

      expect(new Set(ids).size).toBe(ids.length)
      for (const entry of blogDocumentToc(body)) {
        expect(ids).toContain(entry.id)
      }
    }
  )
})
