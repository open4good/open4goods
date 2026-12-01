import { existsSync, readFileSync, readdirSync } from 'node:fs'
import { resolve } from 'node:path'

import MarkdownIt from 'markdown-it'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  blogDocToSitemapUrl,
  findBlogDocBySlug,
  listBlogDocs,
  resolveRelativeImageSrc,
  toBlogArticleDocumentDto,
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

const fakeEvent = {} as Parameters<typeof listBlogDocs>[0]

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
    it('maps dates to epoch ms and slug to the url field', async () => {
      const dto = await toBlogPostDto(
        doc({
          path: '/blog/fr/hello-world',
          rawbody: '---\ntitle: x\n---\nHello **world**',
        })
      )

      expect(dto.url).toBe('hello-world')
      expect(dto.createdMs).toBe(Date.parse('2026-01-01T00:00:00Z'))
      expect(dto.modifiedMs).toBe(Date.parse('2026-01-02T00:00:00Z'))
      expect(dto.body).toContain('<strong>world</strong>')
    })

    it('unwraps a bare [assistant] marker out of its markdown-it paragraph wrapper', async () => {
      const dto = await toBlogPostDto(
        doc({ rawbody: '---\ntitle: x\n---\nBefore\n\n[assistant]\n\nAfter' })
      )

      expect(dto.body).toContain('[assistant]')
      expect(dto.body).not.toContain('<p>[assistant]</p>')
    })

    it('renders the ::nudger-assistant directive as the bare [assistant] marker', async () => {
      for (const directive of [
        '::nudger-assistant\n::',
        '::nudger-assistant',
      ]) {
        const dto = await toBlogPostDto(
          doc({
            rawbody: `---\ntitle: x\n---\nBefore\n\n${directive}\n\nAfter`,
          })
        )

        expect(dto.body).toBe('<p>Before</p>\n[assistant]\n<p>After</p>\n')
      }
    })

    it('renders the assistant of the migrated TV size article once', async () => {
      const rawbody = readFileSync(
        resolve(
          process.cwd(),
          'content/blog/fr/quelle-taille-de-tv-choisir-pour-son-salon.md'
        ),
        'utf8'
      )
      const dto = await toBlogPostDto(doc({ rawbody }))

      expect(dto.body!.split('[assistant]')).toHaveLength(2)
      expect(dto.body).not.toContain('nudger-assistant')
    })

    it('rewrites relative inline image references in the rendered body', async () => {
      const dto = await toBlogPostDto(
        doc({
          path: '/blog/fr/some-post',
          rawbody: '---\ntitle: Some post\n---\n![](cover.png)',
        })
      )

      expect(dto.body).toContain('/images/blog/some-post/cover.png')
    })
  })

  describe('toBlogArticleDocumentDto', () => {
    it('keeps the metadata of toBlogPostDto and serves the parsed body', async () => {
      const source = doc({
        path: '/blog/fr/taille-tv',
        rawbody: '---\ntitle: x\n---\nHello',
        body: {
          type: 'minimark',
          value: [
            ['p', {}, 'Hello'],
            ['p', {}, '[assistant]'],
            ['p', {}, ['span', {}, 'assistant']],
            ['nudger-assistant', {}],
            ['p', {}, ['img', { src: 'salon.jpg', alt: 'Salon' }]],
            ['p', {}, ['img', { src: '/images/a.png', alt: '' }]],
            ['p', {}, ['img', { src: 'https://cdn.example/b.png', alt: '' }]],
            ['figure', { src: 'four.jpg', alt: 'Four', caption: 'Un four' }],
          ],
          toc: { links: [{ id: 'un', depth: 2, text: 'Un' }] },
        },
      })

      const { body: _html, ...meta } = await toBlogPostDto(source)
      const dto = toBlogArticleDocumentDto(source)
      const { document, ...documentMeta } = dto

      expect(documentMeta).toEqual(meta)
      expect('body' in dto).toBe(false)
      expect(document.body).toEqual({
        type: 'minimark',
        value: [
          ['p', {}, 'Hello'],
          ['nudger-assistant', {}],
          ['nudger-assistant', {}],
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
      expect(toBlogArticleDocumentDto(doc({})).document.body).toEqual({
        type: 'minimark',
        value: [],
      })
    })
  })

  describe('heading anchors and figures', () => {
    const render = async (md: string) =>
      (await toBlogPostDto(doc({ rawbody: `---\ntitle: x\n---\n${md}` })))
        .body ?? ''

    it('gives H2/H3 an accent-free slug id and leaves other headings alone', async () => {
      const body = await render(
        "## Qu'est-ce que l'énergie ?\n\n### Été à Zürich\n\n#### Four"
      )
      expect(body).toContain('<h2 id="qu-est-ce-que-l-energie">')
      expect(body).toContain('<h3 id="ete-a-zurich">')
      expect(body).toContain('<h4>')
    })

    it('suffixes duplicate ids with -2, -3', async () => {
      const body = await render('## Choix\n\n## Choix\n\n### Choix')
      expect(body).toContain('id="choix"')
      expect(body).toContain('id="choix-2"')
      expect(body).toContain('id="choix-3"')
    })

    it('renders a titled image as figure/figcaption', async () => {
      const body = await render('![Un salon](salon.png "Le <salon> idéal")')
      expect(body).toContain('<figure>')
      expect(body).toContain('<figcaption>Le &lt;salon&gt; idéal</figcaption>')
      expect(body).not.toContain('title=')
    })

    it('leaves an image without title in its paragraph', async () => {
      const body = await render('![Un salon](salon.png)')
      expect(body).toContain('<p><img')
      expect(body).not.toContain('figure')
    })

    it('keeps ids, figure and figcaption through the article sanitizer', async () => {
      const { _sanitizeHtml } = await import('~~/shared/utils/sanitizer')
      const body = await render('## Titre\n\n![a](b.png "Légende")')
      const { sanitizedHtml } = _sanitizeHtml(body)
      expect(sanitizedHtml.value).toContain('<h2 id="titre">')
      expect(sanitizedHtml.value).toContain('<figcaption>Légende</figcaption>')
    })
  })

  describe('product widget directive', () => {
    const render = async (body: string) =>
      (await toBlogPostDto(doc({ rawbody: `---\ntitle: x\n---\n${body}` })))
        .body ?? ''

    it('renders the directive and its closing line as a validated marker', async () => {
      const body = await render(
        'Before\n\n::guide-product-grid{vertical="tv" subcategory="tv_55_inches" top="3"}\n::\n\nAfter'
      )

      expect(body).toBe(
        '<p>Before</p>\n<div data-product-widget="tv|tv_55_inches|3"></div>\n<p>After</p>\n'
      )
    })

    it('renders the tv-size-calculator directive as a validated marker', async () => {
      const body = await render(
        'Before\n\n::tv-size-calculator{default-distance="2.5" default-resolution="full-hd"}\n::\n\nAfter'
      )

      expect(body).toBe(
        '<p>Before</p>\n<div data-tv-size-calculator="2.5|full-hd"></div>\n<p>After</p>\n'
      )
    })

    it('renders the three TV widgets of the Black Friday article', async () => {
      const rawbody = readFileSync(
        resolve(
          process.cwd(),
          'content/blog/fr/black-friday-tv-reperer-fausses-promotions.md'
        ),
        'utf-8'
      )
      const dto = await toBlogPostDto(
        doc({
          path: '/blog/fr/black-friday-tv-reperer-fausses-promotions',
          rawbody,
        })
      )

      const markers = dto.body?.match(/data-product-widget="[^"]*"/g)
      expect(markers).toEqual([
        'data-product-widget="tv|tv_43_inches|3"',
        'data-product-widget="tv|tv_55_inches|3"',
        'data-product-widget="tv|tv_65_inches|3"',
      ])
    })

    it('accepts a directive without closing line, right after a paragraph', async () => {
      const body = await render(
        'Before\n::guide-product-grid{vertical="oven"}\nAfter'
      )

      expect(body).toBe(
        '<p>Before</p>\n<div data-product-widget="oven||3"></div>\n<p>After</p>\n'
      )
    })

    it('renders nothing for invalid attributes, without breaking the body', async () => {
      const body = await render(
        'Before\n\n::guide-product-grid{vertical="<img src=x onerror=alert(1)>"}\n::\n\nAfter'
      )

      expect(body).toBe('<p>Before</p>\n<p>After</p>\n')
    })

    it('leaves a malformed directive as escaped text', async () => {
      const body = await render('::guide-product-grid{vertical="tv"')

      expect(body).not.toContain('data-product-widget')
      expect(body).toContain('::guide-product-grid{vertical=&quot;tv&quot;')
    })

    it('keeps the directive literal inside a code block', async () => {
      const body = await render(
        '```md\n::guide-product-grid{vertical="tv"}\n```'
      )

      expect(body).not.toContain('data-product-widget')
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
 * GOU-2225: the product widget rule must not change the HTML of posts that do not use it.
 */
describe('blog content without product widget', () => {
  const contentDir = resolve(process.cwd(), 'content/blog/fr')
  const plain = new MarkdownIt({ html: false, linkify: true })
  const files = readdirSync(contentDir).filter(
    name =>
      name.endsWith('.md') &&
      !readFileSync(resolve(contentDir, name), 'utf-8').includes(
        '::guide-product-grid'
      )
  )

  it.each(files)(
    '%s renders as plain markdown-it, apart from heading ids',
    async fileName => {
      const rawbody = readFileSync(resolve(contentDir, fileName), 'utf-8')
      const slug = fileName.replace(/\.md$/, '')
      const dto = await toBlogPostDto(
        doc({ path: `/blog/fr/${slug}`, rawbody })
      )
      const expected = resolveRelativeImageSrc(
        plain
          .render(rawbody.replace(/^---\n[\s\S]*?\n---\n/, ''))
          .replace('<p>[assistant]</p>', '[assistant]'),
        slug
      )

      expect(dto.body?.replace(/(<h[23]) id="[^"]*"/g, '$1')).toBe(expected)
    }
  )
})

/**
 * GOU-3387: a published post must not show an MDC directive (`::name` or its closing `::`) as text
 * in the flag-off chain, the production one: a directive used before markdown-it knows it, or a
 * rule lost in a merge, is printed raw. Drafts may use blocks only the MDC chain renders.
 */
describe('blog directives in the markdown-it chain', () => {
  const contentDir = resolve(process.cwd(), 'content/blog/fr')
  const published = readdirSync(contentDir).filter(
    name =>
      name.endsWith('.md') &&
      !/^draft:\s*true\s*$/m.test(
        readFileSync(resolve(contentDir, name), 'utf-8')
      )
  )

  it('found published posts with directives', () => {
    expect(
      published.filter(name =>
        /^::[a-z]/m.test(readFileSync(resolve(contentDir, name), 'utf-8'))
      ).length
    ).toBeGreaterThan(0)
  })

  it.each(published)('%s renders no directive as text', async fileName => {
    const rawbody = readFileSync(resolve(contentDir, fileName), 'utf-8')
    const slug = fileName.replace(/\.md$/, '')
    const dto = await toBlogPostDto(doc({ path: `/blog/fr/${slug}`, rawbody }))

    expect(dto.body).not.toMatch(/::[a-z]|(?:^|[>\n])::\s*(?:[<\n]|$)/)
  })
})

describe('resolveRelativeImageSrc', () => {
  it('rewrites a bare filename to the slug image folder', () => {
    const html = '<p><img src="tv-planet-bad.jpeg" alt=""></p>'
    expect(
      resolveRelativeImageSrc(html, 'impact-ecologique-des-televiseurs')
    ).toBe(
      '<p><img src="/images/blog/impact-ecologique-des-televiseurs/tv-planet-bad.jpeg" alt=""></p>'
    )
  })

  it('leaves a root-relative path untouched', () => {
    const html = '<img src="/images/blog/some-slug/already-rooted.png">'
    expect(resolveRelativeImageSrc(html, 'some-slug')).toBe(html)
  })

  it('leaves an absolute URL untouched', () => {
    const html = '<img src="https://cdn.example.com/image.png">'
    expect(resolveRelativeImageSrc(html, 'some-slug')).toBe(html)
  })

  it('leaves a protocol-relative URL untouched', () => {
    const html = '<img src="//cdn.example.com/image.png">'
    expect(resolveRelativeImageSrc(html, 'some-slug')).toBe(html)
  })

  it('leaves a data: URI untouched', () => {
    const html = '<img src="data:image/png;base64,abc123">'
    expect(resolveRelativeImageSrc(html, 'some-slug')).toBe(html)
  })

  it('leaves a fragment-only reference untouched', () => {
    const html = '<img src="#some-anchor">'
    expect(resolveRelativeImageSrc(html, 'some-slug')).toBe(html)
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
