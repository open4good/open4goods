import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import {
  beforeAll,
  describe,
  it,
  expect,
  vi,
  beforeEach,
  afterAll,
} from 'vitest'
import { defineComponent, h, ref, computed } from 'vue'
import enUS from '../../i18n/locales/en-US.json'
import frFR from '../../i18n/locales/fr-FR.json'

const messages: Record<string, unknown> = {
  'home.hero.search.label': 'Search for a product',
  'home.hero.search.placeholder': 'Search a product',
  'home.hero.title': 'Nudger: The eco-friendly comparator',
  'home.problems.title': 'Too many labels, not enough clarity?',
  'home.problems.items.labelsOverload':
    'Lost in the jungle of labels? Hard to truly compare.',
  'home.problems.items.budgetVsEcology':
    'Ecology versus budget? Tired of choosing between the two.',
  'home.problems.items.tooManyTabs': 'Eight tabs open? One place is enough.',
  'home.solution.description':
    'Nudger combines environmental, technical and pricing insights to simplify every decision.',
  'home.solution.benefits.time.title': 'Save time',
  'home.solution.benefits.savings.title': 'Save money',
  'home.solution.benefits.savings.description': 'Price comparison built in.',
  'home.solution.benefits.planet.title': 'Shop better',
  'home.features.title': 'Key features',
  'home.features.subtitle': 'See what Nudger puts at your fingertips.',
  'home.features.cards.impactScore.title': 'AI Impact Score',
  'home.features.cards.impactScore.description':
    'A clear ecological score (5 criteria, AI used with restraint).',
  'home.features.cards.priceComparison.title': 'Price comparison + history',
  'home.features.cards.priceComparison.description':
    'Pay the right price at the right time.',
  'home.features.cards.openIndependent.title': 'Open & independent',
  'home.features.cards.openIndependent.description':
    'Open source, open data, no brand influence.',
  'home.features.cards.noTracking.title': 'Zero tracking',
  'home.features.cards.noTracking.description':
    'We track products, not you. Cookies are for eating.',
  'home.categories.title': 'Popular categories',
  'home.categories.subtitle': '',
  'home.categories.cta': 'Browse products',
  'home.categories.impactLink': 'ImpactScore televisions',
  'home.categories.fallbackTitle': 'Category',
  'home.categories.fallbackDescription':
    'Fallback description for the category.',
  'home.categories.carouselAriaLabel': 'Categories carousel',
  'home.categories.bannerAriaLabel': 'Browse highlighted categories',
  'home.categories.scrollPrevious': 'Scroll to previous categories',
  'home.categories.scrollNext': 'Scroll to next categories',
  'home.categories.impactLinkAria': 'Open Impact Score details for {category}',
  'home.categories.emptyState': 'Categories coming soon.',
  'home.categories.items.electronics.title': 'Electronics',
  'home.categories.items.electronics.description': 'Smartphones, TVs, audio…',
  'home.categories.items.appliances.title': 'Appliances',
  'home.categories.items.appliances.description':
    'Washing machines, dishwashers, fridges…',
  'home.blog.title': 'Live from the blog',
  'home.blog.subtitle': 'Latest stories from the team.',
  'home.blog.cta': 'Browse all articles',
  'home.blog.readMore': 'Read article',
  'home.blog.emptyState': 'No blog posts yet.',
  'home.blog.carouselAriaLabel': 'Featured blog posts carousel',
  'home.objections.title': 'Straight questions, clear answers',
  'home.objections.subtitle': 'The topics we hear about the most.',
  'home.objections.items.aiEnergy.question': 'Does AI burn too much energy?',
  'home.objections.items.aiEnergy.answer':
    'Frugal AI, optimised computations, net positive impact.',
  'home.objections.items.reuse.question': 'Is true frugality all about reuse?',
  'home.objections.items.reuse.answer':
    'We promote using less first, then better.',
  'home.objections.items.independence.question': 'Are you independent?',
  'home.objections.items.independence.answer':
    'Yes. Results stay neutral, code is open.',
  'home.faq.title': 'FAQ',
  'home.faq.subtitle': 'Quick answers to the most common questions.',
  'home.faq.items.free.question': 'Is Nudger free?',
  'home.faq.items.free.answer':
    "Yes, Nudger is completely free for you!<br/><br/>We earn money through affiliate partnerships. That means we receive a commission when you click Nudger offers and complete your purchase with our partner merchants.<br/><br/>It's the same model used by comparison sites and it never changes the price of the products you see on Nudger.",
  'home.faq.items.account.question': 'Do I need an account?',
  'home.faq.items.account.answer':
    "<b>Not at all!</b><br/>Every feature is available without creating an account on our platform.<br/>That's how we protect your privacy, too.",
  'home.faq.items.impactScore.question':
    'How do you calculate the Impact Score?',
  'home.faq.items.impactScore.answer':
    'This is where Nudger shines.<br/><br/>We aim to guide you through the realm of possibilities rather than provide absolute judgments.<br/><ul><li>We analyse every data point we have related to ecological and societal impact.</li><li>We compare products against each other using our Impact Score.</li><li>Advanced AI systems adjust how each criterion is weighted.</li></ul>And the whole process stays fully transparent.',
  'home.faq.items.impactScore.cta': 'Learn more',
  'home.faq.items.impactScore.ctaAria': 'Open the detailed Impact Score page',
  'home.faq.items.dataFreshness.question': 'Are the data kept up to date?',
  'home.faq.items.dataFreshness.answer':
    'Yes, our product data is refreshed <b>twice a day</b> to track offer changes as closely as possible.',
  'home.faq.agent.eyebrow': 'Your AI result here',
  'home.faq.agent.title': 'Ask your question, we’ll pin it to the FAQ',
  'home.faq.agent.subtitle': 'Your question and the AI result will show below.',
  'home.faq.agent.dynamicAnswerWithLink': 'See the detailed AI answer: {link}',
  'home.faq.agent.dynamicAnswerWithState': 'Answer in progress ({state}).',
  'home.faq.agent.dynamicAnswerPending': 'Thanks! Your question is in queue.',
  'home.faq.agent.preview.eyebrow': 'Live AI feed',
  'home.faq.agent.preview.title': 'Latest AI answer',
  'home.faq.agent.preview.subtitle':
    'The freshest public question appears here.',
  'home.faq.agent.preview.label': 'Latest question',
  'home.faq.agent.preview.status': 'Status: {status}',
  'home.faq.agent.preview.statusPending': 'Status pending',
  'home.faq.agent.preview.cta': 'Open the result',
  'home.faq.agent.preview.helper': 'Opens the last public response',
  'home.faq.agent.preview.questionFallback':
    'Your AI question will surface here.',
  'home.cta.title': 'Ready to buy better without overspending?',
  'home.cta.subtitle': 'Restart a search or explore the analysed offers.',
  'home.cta.button': 'Start a search',
  'home.cta.searchSubmit': 'Launch search',
  'home.cta.browseTaxonomy': 'Explore categories',
  'home.seo.title': 'Nudger – Responsible shopping made easy',
  'home.seo.description':
    'Compare the environmental impact and prices of over {count} million products with Nudger.',
  'home.seo.imageAlt': 'Illustration of the Nudger dashboard',
  'siteIdentity.siteName': 'Nudger',
}

const interpolate = (template: string, params: Record<string, unknown> = {}) =>
  template.replace(/\{(\w+)\}/g, (match, token) => {
    const value = params[token]
    return value != null ? String(value) : match
  })

const selectPluralForm = (template: string, count?: number) => {
  if (!template.includes('|') || typeof count !== 'number') {
    return template
  }

  const [singular, plural] = template.split('|').map(part => part.trim())

  return (count <= 1 ? singular : plural) ?? template
}

const translate = (
  key: string,
  params: Record<string, unknown> = {},
  count?: number
) => {
  const value = messages[key]

  if (typeof value === 'string') {
    const template = selectPluralForm(value, count)
    return interpolate(template, params)
  }

  return typeof value === 'number' ? String(value) : key
}

const localeRef = ref('fr-FR')
const headSpy = vi.fn()
const routerPush = vi.fn()
const routerReplace = vi.fn()
const localePathMock = vi.fn((to: unknown) => {
  if (typeof to === 'string') {
    return `/localized/${to}`
  }

  if (to && typeof to === 'object' && 'name' in to) {
    const name = String(to.name)
    const query =
      'query' in to &&
      to.query &&
      typeof to.query === 'object' &&
      'q' in to.query
        ? `?q=${String((to.query as Record<string, unknown>).q ?? '')}`
        : ''
    return `/localized/${name}${query}`
  }

  return '/localized'
})

function useLocalePathMock() {
  return (to: unknown) => localePathMock(to)
}

const categoriesMockData = ref([
  {
    id: 'category-1',
    verticalHomeTitle: 'Electronics',
    verticalHomeDescription: 'Tech products',
    verticalHomeUrl: 'electronics',
    popular: true,
    enabled: true,
  },
  {
    id: 'category-2',
    verticalHomeTitle: 'Appliances',
    verticalHomeDescription: 'Home essentials',
    verticalHomeUrl: 'appliances',
    popular: false,
    enabled: true,
  },
])

const categoriesLoadingRef = ref(false)
const fetchCategoriesMock = vi.fn().mockResolvedValue(categoriesMockData.value)

const blogArticlesMock = ref([
  {
    url: 'latest-post',
    title: 'Latest post',
    summary: 'Fresh content from the blog.',
    createdMs: 1736899200000,
  },
  {
    url: 'another-post',
    title: 'Another story',
    summary: 'Second blog highlight.',
    createdMs: 1736208000000,
  },
])

const blogLoadingRef = ref(false)
const fetchArticlesMock = vi.fn().mockResolvedValue(blogArticlesMock.value)

function useCategoriesComposable() {
  return {
    categories: computed(() => categoriesMockData.value),
    fetchCategories: fetchCategoriesMock,
    loading: categoriesLoadingRef,
    error: computed(() => null),
    activeCategoryId: computed(() => null),
    currentCategory: computed(() => null),
    clearError: vi.fn(),
    resetCategorySelection: vi.fn(),
  }
}

function useBlogComposable() {
  return {
    paginatedArticles: computed(() => blogArticlesMock.value),
    fetchArticles: fetchArticlesMock,
    loading: blogLoadingRef,
    articles: computed(() => blogArticlesMock.value),
    currentArticle: computed(() => null),
    tags: computed(() => []),
    selectedTag: computed(() => null),
    changePage: vi.fn(),
    fetchTags: vi.fn(),
    selectTag: vi.fn(),
    fetchArticle: vi.fn(),
    clearCurrentArticle: vi.fn(),
    clearError: vi.fn(),
    error: computed(() => null),
    pagination: computed(() => ({
      page: 1,
      size: 6,
      totalElements: blogArticlesMock.value.length,
      totalPages: 1,
    })),
  }
}

mockNuxtImport('useI18n', () => () => ({
  t: (
    key: string,
    choiceOrParams?: number | Record<string, unknown>,
    params?: Record<string, unknown>
  ) => {
    const resolvedParams =
      typeof choiceOrParams === 'object' && choiceOrParams != null
        ? choiceOrParams
        : (params ?? {})

    const count =
      typeof choiceOrParams === 'number'
        ? choiceOrParams
        : typeof params === 'number'
          ? params
          : (resolvedParams as { count?: number }).count

    return translate(key, resolvedParams, count)
  },
  n: (value: number) => String(value),
  tm: (key: string) => messages[key],
  te: (key: string) => Boolean(messages[key]),
  locale: localeRef,
  availableLocales: ['fr-FR', 'en-US'],
}))

const smAndDownMock = ref(false)

vi.mock('vuetify', async importOriginal => {
  const actual = await importOriginal<typeof import('vuetify')>()

  return {
    ...actual,
    useDisplay: () => ({ ...actual.useDisplay(), smAndDown: smAndDownMock }),
  }
})

mockNuxtImport('useRouter', original => () => ({
  ...original(),
  push: routerPush,
  replace: routerReplace,
}))

mockNuxtImport('useLocalePath', () => useLocalePathMock)
mockNuxtImport('useRequestURL', () => () => new URL('https://nudger.test/fr/'))
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useHead', () => (input: unknown) => {
  const value = typeof input === 'function' ? input() : input
  headSpy(value)
  return value
})

const affiliationPartnersMock = [
  { id: 'partner-1', name: 'Partner 1' },
  { id: 'partner-2', name: 'Partner 2' },
  { id: 'partner-3', name: 'Partner 3' },
]

const fetchSpy = vi.fn(() => {
  return Promise.resolve(affiliationPartnersMock)
})

// In a hook: the app replaces `$fetch` when it starts.
beforeAll(() => {
  vi.stubGlobal('$fetch', fetchSpy)
})

vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: useCategoriesComposable,
}))

vi.mock('~/composables/categories/useCategories.ts', () => ({
  useCategories: useCategoriesComposable,
}))

vi.mock('~/composables/blog/useBlog', () => ({
  useBlog: useBlogComposable,
}))

vi.mock('~/composables/blog/useBlog.ts', () => ({
  useBlog: useBlogComposable,
}))

const simpleStub = (tag: string) =>
  defineComponent({
    name: `${tag}-stub`,
    setup(_props, { slots, attrs }) {
      return () => h(tag, attrs, slots.default?.())
    },
  })

const VTextFieldStub = defineComponent({
  name: 'VTextFieldStub',
  props: {
    modelValue: { type: String, default: '' },
  },
  emits: ['update:modelValue'],
  setup(props, { emit, attrs }) {
    const onInput = (event: Event) => {
      const target = event.target as HTMLInputElement
      emit('update:modelValue', target.value)
    }

    return () => h('input', { ...attrs, value: props.modelValue, onInput })
  },
})

const SearchSuggestFieldStub = defineComponent({
  name: 'SearchSuggestFieldStub',
  props: {
    modelValue: { type: String, default: '' },
  },
  emits: [
    'update:modelValue',
    'clear',
    'select-category',
    'select-product',
    'submit',
  ],
  setup(props, { emit, attrs }) {
    const onInput = (event: Event) => {
      const target = event.target as HTMLInputElement
      emit('update:modelValue', target.value)
    }

    const onKeydown = (event: KeyboardEvent) => {
      if (event.key === 'Enter' && !event.isComposing) {
        emit('submit')
      }
    }

    return () =>
      h('input', {
        ...attrs,
        value: props.modelValue,
        onInput,
        onKeydown,
      })
  },
})

const VBtnStub = defineComponent({
  name: 'VBtnStub',
  props: {
    type: { type: String, default: 'button' },
  },
  setup(props, { slots, attrs }) {
    return () => h('button', { ...attrs, type: props.type }, slots.default?.())
  },
})

const VIconStub = defineComponent({
  name: 'VIconStub',
  props: {
    icon: { type: String, default: '' },
  },
  setup(props, { attrs }) {
    return () => h('span', { ...attrs, 'data-icon': props.icon }, props.icon)
  },
})

const VImgStub = defineComponent({
  name: 'VImgStub',
  props: {
    src: { type: String, default: '' },
    alt: { type: String, default: '' },
  },
  setup(props, { attrs }) {
    return () => h('img', { ...attrs, src: props.src, alt: props.alt })
  },
})

const NuxtLinkStub = defineComponent({
  name: 'NuxtLinkStub',
  props: {
    to: { type: [String, Object], default: '' },
  },
  setup(props, { slots, attrs }) {
    const href =
      typeof props.to === 'string' ? props.to : JSON.stringify(props.to)
    return () => h('a', { ...attrs, href }, slots.default?.())
  },
})

const HomeBlogCarouselStub = defineComponent({
  name: 'HomeBlogCarouselStub',
  props: {
    items: { type: Array, default: () => [] },
  },
  setup(props) {
    return () =>
      h(
        'div',
        { class: 'home-blog-carousel-stub' },
        (props.items as Array<{ title?: string }>)
          .map(item => item.title)
          .join('|')
      )
  },
})

const mountHomePage = async (stubs: Record<string, boolean> = {}) => {
  const component = (await import('./index.vue')).default
  return mountSuspended(component, {
    global: {
      stubs: {
        VContainer: simpleStub('div'),
        VRow: simpleStub('div'),
        VCol: simpleStub('div'),
        VCard: simpleStub('div'),
        VSheet: simpleStub('div'),
        VAlert: simpleStub('div'),
        VSkeletonLoader: simpleStub('div'),
        VIcon: VIconStub,
        VBtn: VBtnStub,
        VTextField: VTextFieldStub,
        VTextarea: simpleStub('div'),
        SearchSuggestField: SearchSuggestFieldStub,
        VImg: VImgStub,
        VDivider: simpleStub('hr'),
        VExpansionPanels: simpleStub('div'),
        VExpansionPanel: simpleStub('div'),
        VExpansionPanelTitle: simpleStub('div'),
        VExpansionPanelText: simpleStub('div'),
        NuxtLink: NuxtLinkStub,
        HomeBlogCarousel: HomeBlogCarouselStub,
        HomeCrawlLinksSection: true,
        HomeVitrineGuides: true,
        ...stubs,
      },
    },
  })
}

const EMOJI = /\p{Extended_Pictographic}|\p{Regional_Indicator}/u

// Both home pages keep the same content while `homeVitrineEnabled` exists (GOU-5944).
describe.each([
  { vitrine: false, banner: 'HomeBannerSection' },
  { vitrine: true, banner: 'HomeVitrineBanner' },
])('Home page (Vitrine: $vitrine)', ({ vitrine, banner: bannerName }) => {
  const guides = vitrine
    ? 'home-vitrine-guides-stub'
    : 'home-crawl-links-section-stub'

  beforeEach(() => {
    useRuntimeConfig().public.homeVitrineEnabled = vitrine
    routerPush.mockReset()
    routerReplace.mockReset()
    localePathMock.mockClear()
    headSpy.mockReset()
    fetchSpy.mockClear()
    fetchCategoriesMock.mockClear()
    fetchArticlesMock.mockClear()
    smAndDownMock.value = false
    localeRef.value = 'fr-FR'
  })

  afterAll(() => {
    useRuntimeConfig().public.homeVitrineEnabled = false
    vi.unstubAllGlobals()
  })

  it('renders only the home page of the flag', async () => {
    const wrapper = await mountHomePage()

    expect(wrapper.find('[data-testid="home-vitrine"]').exists()).toBe(vitrine)
    expect(wrapper.findComponent({ name: bannerName }).exists()).toBe(true)
    expect(wrapper.findAll('[data-testid="home-banner"]')).toHaveLength(1)
  })

  it.each([false, true])(
    'renders the buying guides block once (small screen: %s)',
    async smallScreen => {
      smAndDownMock.value = smallScreen

      const wrapper = await mountHomePage()

      expect(wrapper.findAll(guides)).toHaveLength(1)
    }
  )

  it.each([false, true])(
    'shows one banner with the categories (small screen: %s)',
    async smallScreen => {
      smAndDownMock.value = smallScreen

      const wrapper = await mountHomePage()

      const banner = wrapper.find('.home-banner')
      expect(banner.exists()).toBe(true)
      expect(wrapper.findAll('h1')).toHaveLength(1)
      expect(banner.find('h1').text()).toBe(messages['home.hero.title'])
      expect(
        banner
          .findAll('.category-illustrated-grid a')
          .map(link => link.attributes('href'))
      ).toEqual(['/electronics', '/appliances'])

      expect(wrapper.findAll(guides)).toHaveLength(1)
    }
  )

  it.runIf(vitrine)('hides the assistant without any category', async () => {
    const categories = categoriesMockData.value
    categoriesMockData.value = []
    const wrapper = await mountHomePage()
    categoriesMockData.value = categories

    expect(wrapper.find('[data-testid="home-vitrine"]').exists()).toBe(true)
    expect(wrapper.find('#home-assistant').exists()).toBe(false)
  })

  it('shows the image of the first section from the server render, with priority in the first screen only', async () => {
    const wrapper = await mountHomePage()

    const image = wrapper.find('#home-essentials img')
    expect(image.attributes('loading')).toBe(vitrine ? 'lazy' : 'eager')
    expect(image.attributes('fetchpriority')).toBe(vitrine ? undefined : 'high')
    expect(wrapper.find('#home-essentials').html()).not.toContain(
      'section-reveal__content--hidden'
    )
  })

  it('shows the highlights once, under titles without emoji in both languages', async () => {
    const wrapper = await mountHomePage()

    const highlights = wrapper.find('#home-promises')
    expect(wrapper.findAll('.home-hero-highlights')).toHaveLength(
      vitrine ? 0 : 1
    )
    // The only count of the mocked answers is that of the partners.
    expect(
      highlights.findAll(vitrine ? 'h3' : 'h2').map(title => title.text())
    ).toEqual([
      'home.promises.titles.impact',
      vitrine
        ? expect.stringContaining('home.vitrine.figures.price.label')
        : 'home.promises.titles.price',
      'home.promises.titles.ethics',
    ])
    expect(highlights.text()).toContain('home.promises.ethics.origin')

    const textsOf = (node: object): string[] =>
      Object.values(node).flatMap(value =>
        typeof value === 'string' ? [value] : textsOf(value)
      )
    const [frTexts, enTexts] = [frFR, enUS].map(({ home }) =>
      textsOf([
        home.banner,
        home.promises.titles,
        home.promises.impact,
        home.promises.price,
        home.promises.ethics,
        home.assistant,
        home.solution.v2,
        home.vitrine,
      ])
    )
    expect(enTexts).toHaveLength(frTexts!.length)
    for (const text of [...frTexts!, ...enTexts!]) {
      expect(text).toBeTruthy()
      expect(text).not.toMatch(EMOJI)
    }
  })

  it('asks for the product shown in detail only with the flag', async () => {
    // The `afterAll` of the first home page has removed it.
    vi.stubGlobal('$fetch', fetchSpy)
    clearNuxtData('home-featured-product')
    await mountHomePage()

    expect(
      (fetchSpy.mock.calls as unknown[][]).filter(
        ([url]) => url === '/api/home/featured-product'
      )
    ).toHaveLength(vitrine ? 1 : 0)
  })

  // Its code and its request wait for the visitor: nothing in the server HTML nor before its place is on screen.
  it('gives the assistant its own section, under its title, loaded once reached', async () => {
    const wrapper = await mountHomePage()

    const section = wrapper.find('#home-assistant')
    expect(section.find('h2').text()).toBe('home.assistant.title')
    expect(section.find('.home-assistant__holder').exists()).toBe(!vitrine)
    expect(
      section.findAll('[data-category]').map(button => button.text())
    ).toEqual(vitrine ? ['Electronics', 'Appliances'] : [])
    expect(wrapper.findComponent({ name: 'NudgeToolWizard' }).exists()).toBe(
      false
    )
    const order = wrapper
      .findAll('#home-essentials, #home-assistant, #home-promises')
      .map(element => element.attributes('id'))
    expect(order).toEqual(
      vitrine
        ? ['home-essentials', 'home-promises', 'home-assistant']
        : ['home-essentials', 'home-assistant', 'home-promises']
    )
  })

  // GOU-5346: neither the section nor its articles in an edition without blog.
  it.each([
    { edition: 'fr-FR', shown: true },
    { edition: 'fr-BE', shown: false },
    { edition: 'de-AT', shown: false },
  ])('blog section in $edition: $shown', async ({ edition, shown }) => {
    localeRef.value = edition
    const articles = blogArticlesMock.value
    // Without article in memory, the page asks for them when it has the section.
    blogArticlesMock.value = []
    clearNuxtData('home-blog-data')

    const wrapper = await mountHomePage()

    expect(wrapper.find('#home-knowledge-blog').exists()).toBe(shown)
    expect(fetchArticlesMock).toHaveBeenCalledTimes(shown ? 1 : 0)

    blogArticlesMock.value = articles
  })

  it('searches from the banner', async () => {
    const wrapper = await mountHomePage()

    await wrapper.find('.home-banner input').setValue('four')
    await wrapper.find('.home-banner form').trigger('submit')
    expect(routerPush).toHaveBeenCalledWith('/localized/search?q=four')
  })

  // The real field: a code read on a small screen searches.
  it.each([
    { smallScreen: true, target: '/localized/search?q=4006381333931' },
    { smallScreen: false, target: '/4006381333931' },
  ])(
    'opens $target for a scanned code (small screen: $smallScreen)',
    async ({ smallScreen, target }) => {
      smAndDownMock.value = smallScreen

      const wrapper = await mountHomePage({ SearchSuggestField: false })
      const field = wrapper
        .findComponent({ name: bannerName })
        .findComponent({ name: 'SearchSuggestField' })
      ;(
        field.vm as unknown as { handleScannerDecode: (code: string) => void }
      ).handleScannerDecode('4006381333931')

      expect(routerPush.mock.calls).toEqual([[target]])
    }
  )

  it('does not register FAQ, SearchAction or breadcrumb structured data', async () => {
    await mountHomePage()

    const keys = headSpy.mock.calls
      .map(([value]) => value)
      .flatMap(entry =>
        entry && typeof entry === 'object' && 'script' in entry
          ? (entry.script as Array<{ key?: string; innerHTML?: string }>)
          : []
      )

    const scriptKeys = keys.map(entry => entry.key)
    expect(scriptKeys).not.toContain('home-faq-jsonld')
    expect(scriptKeys).not.toContain('home-breadcrumb-jsonld')
    expect(scriptKeys).toContain('home-organization-jsonld')

    const serialized = keys.map(entry => entry.innerHTML ?? '').join('')
    expect(serialized).not.toContain('SearchAction')
    expect(serialized).not.toContain('FAQPage')
    expect(serialized).not.toContain('BreadcrumbList')
    expect(serialized).toContain('/#organization')
  })
})
