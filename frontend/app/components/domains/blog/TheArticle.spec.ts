import { mockNuxtImport, mountSuspended } from '@nuxt/test-utils/runtime'
import { ref } from 'vue'
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'

const seoMetaSpy = vi.fn()
const navigateToSpy = vi.fn()

mockNuxtImport('navigateTo', () => (to: unknown) => navigateToSpy(to))

mockNuxtImport('useHead', () => vi.fn())
mockNuxtImport('useSeoMeta', () => (input: unknown) => seoMetaSpy(input))
mockNuxtImport(
  'useRequestURL',
  () => () => new URL('https://example.com/blog/test-article')
)

vi.mock('#i18n', () => ({
  useLocalePath: () => (input: unknown) =>
    typeof input === 'string' ? input : '/',
}))

vi.mock('~/components/shared/images/RobustImage.vue', () => ({
  default: {
    name: 'RobustImageStub',
    props: ['src', 'alt', 'width', 'height'],
    template: '<div class="robust-image-stub" />',
  },
}))

vi.mock('~/components/product/GuideProductGrid.vue', () => ({
  default: {
    name: 'GuideProductGridStub',
    props: {
      vertical: String,
      subcategory: String,
      top: Number,
      requireOffers: Boolean,
      hideWhenEmpty: Boolean,
      seeAllCategory: Boolean,
    },
    template:
      '<div class="guide-product-grid-stub" :data-vertical="vertical" :data-subcategory="subcategory" :data-top="top" :data-offers="String(requireOffers)" :data-see-all="String(seeAllCategory)" />',
  },
}))

const isLoggedInRef = ref(true)

vi.mock('~/composables/useAuth', () => ({
  useAuth: () => ({
    isLoggedIn: isLoggedInRef,
  }),
}))

vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (key: string, params: Record<string, unknown> = {}) => {
      switch (key) {
        case 'blog.article.readingTime':
          return `Approx. ${params.minutes} min read`
        case 'blog.article.updated':
          return `Updated ${params.date}`
        case 'blog.article.featuredImageAlt':
          return `Featured image for ${params.title}`
        case 'blog.article.empty':
          return 'The content of this article will be available soon.'
        case 'blog.breadcrumbs.home':
          return 'Home'
        case 'blog.breadcrumbs.blog':
          return 'Blog'
        case 'blog.article.readingTimeShort':
          return `${params.minutes} min`
        case 'siteIdentity.siteName':
          return 'Nudger'
        case 'siteIdentity.links.linkedin':
          return 'https://www.linkedin.com/company/nudger/'
        default:
          return key
      }
    },
    locale: ref('en-US'),
  }),
}))

// The component reads the flag in setup: set it on the test app's runtime config.
const setDesignV1 = (enabled: boolean) => {
  useRuntimeConfig().public.designV1Enabled = enabled
}

// designV1Enabled is on by default (GOU-4203): the cases below cover the current themes unless they turn it on.
beforeEach(() => {
  useRuntimeConfig().public.designV1Enabled = false
})

describe('TheArticle.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    isLoggedInRef.value = true
  })

  afterEach(() => {
    setDesignV1(false)
  })

  const baseArticle = {
    url: 'test-article',
    title: 'A Nuxt powered article',
    summary: 'Short summary of the article for SEO and preview cards.',
    author: 'Jane Doe',
    category: ['Nuxt', 'Vue'],
    image: 'https://example.com/image.jpg',
    body: '<p>Hello <strong>world</strong>!</p>',
    createdMs: Date.UTC(2024, 0, 10),
    modifiedMs: Date.UTC(2024, 0, 12),
  }

  const mountComponent = async (overrides: Record<string, unknown> = {}) => {
    const props = { article: { ...baseArticle, ...overrides } }
    const componentModule = await import('./TheArticle.vue')
    const TheArticle = componentModule.default

    return mountSuspended(TheArticle, {
      props,
      global: {
        stubs: {
          VChip: {
            template: '<span class="v-chip"><slot /></span>',
            props: ['to', 'link', 'color', 'variant', 'size'],
          },
          VIcon: {
            template: '<span class="v-icon"><slot /></span>',
          },
          VDivider: {
            template: '<hr />',
          },
          VAlert: {
            template: '<div class="v-alert"><slot /></div>',
            props: ['type', 'variant'],
          },
        },
      },
    })
  }

  test('keeps the article header without the banner when designV1Enabled is off', async () => {
    const wrapper = await mountComponent()

    expect(wrapper.find('[data-testid="page-banner"]').exists()).toBe(false)
    expect(wrapper.find('.article-header').exists()).toBe(true)
  })

  test('renders the white banner with a rule when designV1Enabled is on (GOU-4006)', async () => {
    setDesignV1(true)
    const wrapper = await mountComponent({
      body: '<p>' + 'word '.repeat(450) + '</p>',
    })

    const banner = wrapper.get('[data-testid="page-banner"]')
    expect(banner.classes()).toContain('page-banner--plain')
    expect(wrapper.findAll('h1')).toHaveLength(1)
    expect(banner.get('h1').text()).toBe(baseArticle.title)
    expect(banner.get('h1').attributes('id')).toBe('blog-article-test-article')
    expect(banner.get('.page-banner__meta').text()).toMatch(
      /^Jane Doe · .+ · 2 min$/
    )
    expect(banner.get('.page-banner__intro').text()).toBe(baseArticle.summary)
    const crumbs = banner.findAll('.category-navigation-breadcrumbs__item')
    expect(crumbs.map(crumb => crumb.text().replace('›', '').trim())).toEqual([
      'Home',
      'Blog',
    ])

    // No category chips nor old header; the BlogPosting microdata stays.
    expect(wrapper.find('.article-header').exists()).toBe(false)
    expect(wrapper.find('[data-test="article-category"]').exists()).toBe(false)
    expect(wrapper.get('meta[itemprop="headline"]').attributes('content')).toBe(
      baseArticle.title
    )
    expect(
      wrapper
        .get('[itemprop="author"] meta[itemprop="name"]')
        .attributes('content')
    ).toBe(baseArticle.author)
  })

  test('renders title, metadata and body content', async () => {
    const wrapper = await mountComponent()

    expect(wrapper.get('[data-test="article-title"]').text()).toBe(
      baseArticle.title
    )
    expect(wrapper.get('[data-test="article-summary"]').text()).toBe(
      baseArticle.summary
    )
    expect(wrapper.get('[data-test="article-author"]').text()).toContain(
      baseArticle.author
    )

    const updated = wrapper.get('[data-test="article-updated"]')
    expect(updated.text()).toContain('Updated')
    expect(updated.find('time').attributes('datetime')).toBe(
      new Date(baseArticle.modifiedMs).toISOString()
    )

    const contentHtml = wrapper.get('[data-test="article-body"]').html()
    expect(contentHtml).toContain('<p>Hello <strong>world</strong>!</p>')
    expect(contentHtml).not.toContain('<script>')

    const categories = wrapper.findAll('[data-test="article-category"]')
    expect(categories).toHaveLength(baseArticle.category.length)
  })

  test('marks the team byline as an Organization and a named byline as a Person', async () => {
    const team = await mountComponent({ author: "l'équipe Nudger" })
    const teamAuthor = team.get(
      '[data-test="article-author"] [itemprop="author"]'
    )
    expect(teamAuthor.attributes('itemtype')).toBe(
      'https://schema.org/Organization'
    )
    expect(teamAuthor.text()).toBe("l'équipe Nudger")

    const person = await mountComponent({ author: 'Thomas' })
    expect(
      person
        .get('[data-test="article-author"] [itemprop="author"]')
        .attributes('itemtype')
    ).toBe('https://schema.org/Person')
  })

  test('falls back to informational message when body is missing', async () => {
    const wrapper = await mountComponent({ body: '' })

    expect(wrapper.find('[data-test="article-body"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="article-empty"]').text()).toContain(
      'The content of this article will be available soon.'
    )
  })

  test('computes reading time when enough text is provided', async () => {
    const longBody = '<p>' + 'word '.repeat(450) + '</p>'
    const wrapper = await mountComponent({ body: longBody })

    const readingTime = wrapper.get('[data-test="article-reading-time"]').text()
    expect(readingTime).toContain('Approx. ')
  })

  test('resolves a root-relative article image into an absolute og:image', async () => {
    await mountComponent({
      image: '/images/blog/test-article/cover.png',
    })

    const seoMetaCall = seoMetaSpy.mock.calls[0]?.[0] as {
      ogImage: { value: string }
    }
    expect(seoMetaCall.ogImage.value).toBe(
      'https://example.com/images/blog/test-article/cover.png'
    )
  })

  test('shows no draft banner and no robots directive on a published article', async () => {
    const wrapper = await mountComponent()

    expect(wrapper.find('[data-test="article-draft-banner"]').exists()).toBe(
      false
    )
    const seoMetaCall = seoMetaSpy.mock.calls[0]?.[0] as {
      robots: { value: string | undefined }
    }
    expect(seoMetaCall.robots.value).toBeUndefined()
  })

  test('flags a draft served for review with a banner and noindex', async () => {
    const wrapper = await mountComponent({ draft: true })

    expect(wrapper.get('[data-test="article-draft-banner"]').text()).toBe(
      'blog.article.draftBanner'
    )
    const seoMetaCall = seoMetaSpy.mock.calls[0]?.[0] as {
      robots: { value: string | undefined }
    }
    expect(seoMetaCall.robots.value).toBe('noindex, nofollow')
  })

  test('renders product widgets in place of their body markers', async () => {
    const wrapper = await mountComponent({
      body: '<p>Intro</p><div data-product-widget="tv|tv_55_inches|3"></div><p>Middle</p><div data-product-widget="oven||4"></div><p>End</p>',
    })

    const html = wrapper.get('[data-test="article-body"]').element
      .parentElement!.innerHTML
    const widgets = wrapper.findAll('.guide-product-grid-stub')
    expect(widgets).toHaveLength(2)
    expect(widgets[0]!.attributes()).toMatchObject({
      'data-vertical': 'tv',
      'data-subcategory': 'tv_55_inches',
      'data-top': '3',
      'data-offers': 'true',
      'data-see-all': 'true',
    })
    expect(widgets[1]!.attributes('data-vertical')).toBe('oven')
    expect(widgets[1]!.attributes('data-subcategory')).toBeUndefined()
    expect(html.indexOf('Intro')).toBeLessThan(html.indexOf('tv_55_inches'))
    expect(html.indexOf('tv_55_inches')).toBeLessThan(html.indexOf('Middle'))
    expect(html).not.toContain('data-product-widget')
  })

  test('renders a body without widget marker as a single HTML part', async () => {
    const wrapper = await mountComponent()

    expect(wrapper.findAll('[data-test="article-body"]')).toHaveLength(1)
    expect(wrapper.find('.guide-product-grid-stub').exists()).toBe(false)
  })
  test('renders a table of contents for an article with at least 3 H2', async () => {
    const wrapper = await mountComponent({
      body: '<h2 id="un">Un</h2><p>A</p><h2 id="deux">Deux</h2><p>B</p><h3 id="sous">Sous</h3><h2 id="trois">Trois &amp; fin</h2><p>C</p>',
    })

    const rail = wrapper.get('[data-test="article-toc-rail"]')
    expect(rail.findAll('button').map(button => button.text())).toEqual([
      'Un',
      'Deux',
      'Trois & fin',
    ])
    expect(wrapper.find('[data-test="article-toc-mobile"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="article-progress"]').exists()).toBe(true)
  })

  test('renders no table of contents for a short article', async () => {
    const wrapper = await mountComponent({
      body: '<h2 id="un">Un</h2><p>A</p><h2 id="deux">Deux</h2><p>B</p>',
    })

    expect(wrapper.find('[data-test="article-toc-rail"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="article-toc-mobile"]').exists()).toBe(
      false
    )
  })

  describe('with the parsed document (MDC chain, GOU-3260)', () => {
    const html =
      '<h2 id="un">Un</h2>\n<p>Hello <strong>world</strong>!</p>\n<h2 id="deux">Deux</h2>\n<div data-product-widget="tv|tv_55_inches|3"></div>\n<h2 id="trois">Trois</h2>\n<p>Voir <a href="/blog/autre">cet article</a>.</p>\n'
    const document = {
      body: {
        type: 'minimark',
        value: [
          ['h2', { id: 'un' }, 'Un'],
          ['p', {}, 'Hello ', ['strong', {}, 'world'], '!'],
          ['h2', { id: 'deux' }, 'Deux'],
          [
            'guide-product-grid',
            { vertical: 'tv', subcategory: 'tv_55_inches', top: '3' },
          ],
          ['guide-product-grid', { vertical: 'Not valid!' }],
          ['h2', { id: 'trois' }, 'Trois'],
          [
            'p',
            {},
            'Voir ',
            ['a', { href: '/blog/autre' }, 'cet article'],
            '.',
          ],
        ],
        toc: {
          links: [
            { id: 'un', depth: 2, text: 'Un' },
            { id: 'deux', depth: 2, text: 'Deux' },
            { id: 'trois', depth: 2, text: 'Trois' },
          ],
        },
      },
    }

    test('renders the body, its widgets and its table of contents from the document', async () => {
      const wrapper = await mountComponent({ body: undefined, document })

      const body = wrapper.get('[data-test="article-body"]')
      expect(body.get('h2#un').text()).toBe('Un')
      expect(body.text()).toContain('Hello world!')
      expect(body.get('a[href="/blog/autre"]').text()).toBe('cet article')
      const widgets = body.findAll('.guide-product-grid-stub')
      expect(widgets).toHaveLength(1)
      expect(widgets[0]!.attributes()).toMatchObject({
        'data-vertical': 'tv',
        'data-subcategory': 'tv_55_inches',
        'data-top': '3',
        'data-offers': 'true',
        'data-see-all': 'true',
      })
      expect(
        wrapper
          .get('[data-test="article-toc-rail"]')
          .findAll('button')
          .map(button => button.text())
      ).toEqual(['Un', 'Deux', 'Trois'])
      expect(wrapper.find('[data-test="article-reading-time"]').exists()).toBe(
        true
      )
    })

    test('derives the description fallback as the HTML chain does', async () => {
      await mountComponent({ summary: '', body: html })
      const fromHtml = seoMetaSpy.mock.calls.at(-1)?.[0].description.value
      await mountComponent({ summary: '', body: undefined, document })
      const fromDocument = seoMetaSpy.mock.calls.at(-1)?.[0].description.value

      expect(fromHtml).toBe('Un Hello world ! Deux Trois Voir cet article .')
      expect(fromDocument).toBe(fromHtml)
    })
  })

  describe('body links (GOU-3785)', () => {
    const body =
      '<p><a href="/televiseurs/haier-123">Haier</a> <a href="https://example.com/tv">ext</a> <a href="/contrib/tok">offer</a></p>'

    const click = (
      wrapper: { find: (s: string) => { element: Element } },
      selector: string,
      init: MouseEventInit = {}
    ) => {
      const event = new MouseEvent('click', {
        bubbles: true,
        cancelable: true,
        button: 0,
        ...init,
      })
      wrapper.find(selector).element.dispatchEvent(event)
      return event
    }

    test('opens internal body links with the router', async () => {
      const wrapper = await mountComponent({ body })

      const event = click(wrapper, 'a[href="/televiseurs/haier-123"]')

      expect(event.defaultPrevented).toBe(true)
      expect(navigateToSpy).toHaveBeenCalledWith('/televiseurs/haier-123')
    })

    test('leaves external links and modified clicks to the browser', async () => {
      const wrapper = await mountComponent({ body })

      const events = [
        click(wrapper, 'a[href="https://example.com/tv"]'),
        click(wrapper, 'a[href="/televiseurs/haier-123"]', { shiftKey: true }),
        click(wrapper, 'a[href="/televiseurs/haier-123"]', { ctrlKey: true }),
      ]

      expect(events.map(e => e.defaultPrevented)).toEqual([false, false, false])
      expect(navigateToSpy).not.toHaveBeenCalled()
    })

    test('adds the article to offer links once mounted', async () => {
      const wrapper = await mountComponent({ body })

      const offer = wrapper.find('a[href^="/contrib/"]')
      expect(offer.attributes('href')).toBe(
        '/contrib/tok?from=%2Fblog%2Ftest-article'
      )
      const event = click(wrapper, 'a[href^="/contrib/"]')
      expect(event.defaultPrevented).toBe(false)
    })
  })
})
