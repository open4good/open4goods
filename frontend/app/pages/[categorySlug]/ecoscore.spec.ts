import {
  mountSuspended,
  mockNuxtImport,
  registerEndpoint,
} from '@nuxt/test-utils/runtime'
import { createError as createH3Error, getQuery, type H3Event } from 'h3'
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { createCsrfFetch } from '~/utils/_csrf-fetch'
import { HTML_CACHE_DEGRADED_CONTEXT_KEY } from '~~/shared/utils/html-cache'
import type {
  BrandRankingDto,
  VerticalConfigFullDto,
} from '~~/shared/api-client'

const selectCategoryBySlugMock = vi.fn()
// Brands rated in the category (GOU-4664), through the Nuxt route /api/brands.
const brandRankingFetch = vi.hoisted(() => vi.fn())
registerEndpoint('/api/brands', (event: H3Event) =>
  brandRankingFetch(getQuery(event))
)
const impactScoreStatsMock = vi.hoisted(() => vi.fn())
registerEndpoint('/api/categories/tv/impact-score-stats', () =>
  impactScoreStatsMock()
)
const useSeoMetaMock = vi.hoisted(() => vi.fn())
const mdAndDown = ref(false)
const localeRef = ref('en-US')

const messages: Record<string, string> = {
  'siteIdentity.siteName': 'Nudger',
  'navigation.home': 'Home',
  'category.ecoscorePage.breadcrumbLeaf': 'Impact Score',
  'category.ecoscorePage.navigation.ariaLabel':
    'Impact Score section navigation',
  'category.ecoscorePage.navigation.availableCriteria': 'Available criteria',
  'category.ecoscorePage.navigation.overview': 'Overview',
  'category.ecoscorePage.navigation.purpose': 'Purpose & data',
  'category.ecoscorePage.navigation.criteria': 'Criteria',
  'category.ecoscorePage.navigation.method': 'Method',
  'category.ecoscorePage.navigation.transparency': 'Transparency',
  'category.ecoscorePage.navigation.aiAudit': 'AI audit',
  'category.ecoscorePage.hero.title': 'Impact Score for {category}',
  'category.ecoscorePage.hero.sentence': 'What makes the score of {category}.',
  'category.ecoscorePage.criteriaTable.title': 'Score criteria',
  'category.ecoscorePage.sections.aiAudit.v1History':
    'This AI audit set up the V1 matrix.',
  'components.impactScore.brandPart.criteria.BRAND_RELIABILITY':
    'Brand reliability',
  'components.impactScore.brandPart.title': 'Brand part of the ImpactScore',
  'components.impactScore.brandPart.method.navigation': 'Brand part',
  'category.ecoscorePage.brands.title': 'Brands rated in this category',
  'category.ecoscorePage.brands.navigation': 'Rated brands',
  'category.ecoscorePage.sections.availableCriteria.title':
    'Available criteria for {category}',
  'category.ecoscorePage.sections.availableCriteria.subtitle':
    'Each Impact Score vertical uses criteria tailored to its products.',
  'category.ecoscorePage.sections.overview.title':
    'Impact Score for {category}',
  'category.ecoscorePage.sections.overview.card.title': 'Nudger Impact Score',
  'category.ecoscorePage.sections.overview.card.description':
    'This page details the criteria and weightings used to assess the environmental impact of this category.',
  'category.ecoscorePage.sections.overview.card.aria':
    'Learn more about the global Impact Score methodology',
  'category.ecoscorePage.sections.overview.card.cta':
    'Understand the global methodology',
  'category.ecoscorePage.sections.overview.card.scoreLabel':
    'Sample Impact Score',
  'category.ecoscorePage.sections.overview.visualization.eyebrow':
    'Impact breakdown',
  'category.ecoscorePage.sections.overview.visualization.title':
    'Score composition',
  'category.ecoscorePage.sections.overview.visualization.subtitle':
    'How the {category} Impact Score is distributed across the criteria.',
  'category.ecoscorePage.sections.overview.visualization.centerLabel':
    'Impact Score {category}',
  'category.ecoscorePage.sections.overview.visualization.weight':
    '{value}% weight',
  'category.ecoscorePage.sections.overview.visualization.weightFallback':
    'Weight pending',
  'category.ecoscorePage.sections.purpose.title':
    'Why and how we score {category}',
  'category.ecoscorePage.sections.purpose.objectiveTitle': 'Objective',
  'category.ecoscorePage.sections.purpose.objectiveFallback':
    'The objective description will be available soon.',
  'category.ecoscorePage.sections.purpose.dataTitle': 'Available data',
  'category.ecoscorePage.sections.purpose.dataFallback':
    'Detailed data for each criterion will be available soon.',
  'category.ecoscorePage.sections.criteria.title':
    'Available criteria for {category}',
  'category.ecoscorePage.sections.criteria.subtitle':
    'Each criterion is weighted to highlight the most useful signals for {category}.',
  'category.ecoscorePage.sections.criteria.coefficientPrefix': 'Counts for',
  'category.ecoscorePage.sections.criteria.coefficientSuffix':
    'in the overall score',
  'category.ecoscorePage.sections.criteria.empty':
    'Criteria will be published soon.',
  'category.ecoscorePage.sections.criteria.utilityLabel': 'Utility',
  'category.ecoscorePage.sections.criteria.utilityAria':
    'Display criterion utility',
  'category.ecoscorePage.sections.transparency.title':
    'Transparency and traceability',
  'category.ecoscorePage.sections.transparency.criticalReviewTitle':
    'Critical review',
  'category.ecoscorePage.sections.transparency.criticalReviewFallback':
    'The critical review will be shared soon.',
  'category.ecoscorePage.sections.transparency.communityTitle':
    'Join the discussion',
  'category.ecoscorePage.sections.transparency.communityBody':
    'The {category} Impact Score definition is public on GitHub. Share your feedback or suggest adjustments.',
  'category.ecoscorePage.sections.transparency.communityCta':
    'View the criteria on GitHub',
  'category.ecoscorePage.sections.aiAudit.weightsAndAuditCta':
    'View the weights and the V1 AI audit on GitHub',
  'category.ecoscorePage.sections.aiAudit.weightsCta':
    'View the weights on GitHub',
  'category.ecoscorePage.sections.transparency.communityIssues':
    'Open an issue',
  'category.ecoscorePage.sections.transparency.cardsTitle':
    'Open methodology resources',
  'category.ecoscorePage.sections.transparency.cards.openSource.title':
    'Open-source methodology',
  'category.ecoscorePage.sections.transparency.cards.openSource.description':
    'Follow our public repositories to track how we refine the Impact Score for {category}.',
  'category.ecoscorePage.sections.transparency.cards.openSource.cta':
    'Explore our open-source approach',
  'category.ecoscorePage.sections.transparency.cards.openSource.aria':
    'Explore open-source resources for the {category} Impact Score',
  'category.ecoscorePage.sections.transparency.cards.openData.title':
    'Open data exports',
  'category.ecoscorePage.sections.transparency.cards.openData.description':
    'Access the datasets powering the Impact Score for {category} and reuse them in your analyses.',
  'category.ecoscorePage.sections.transparency.cards.openData.cta':
    'Browse the data workspace',
  'category.ecoscorePage.sections.transparency.cards.openData.aria':
    'Browse open data resources for the {category} Impact Score',
  'category.ecoscorePage.sections.transparency.tableTitle':
    'Coefficient summary',
  'category.ecoscorePage.sections.transparency.tableHelperWithoutAudit':
    'Coefficients applied by method v{version}.',
  'category.ecoscorePage.sections.transparency.tableHelperV2':
    'Coefficients applied by method v{version}. The AI proposal covered V1.',
  'category.ecoscorePage.sections.transparency.tableHelper':
    'Comparison between the AI-generated proposal and the coefficients currently applied.',
  'category.ecoscorePage.sections.transparency.tableFallback':
    'Detailed coefficients will be published soon.',
  'category.ecoscorePage.sections.transparency.tableHeaders.name':
    'Criterion name',
  'category.ecoscorePage.sections.transparency.tableHeaders.proposed':
    'Proposed coef.',
  'category.ecoscorePage.sections.transparency.tableHeaders.applied':
    'Applied coef.',
  'category.ecoscorePage.sections.aiAudit.title':
    'Impact Score generation audit',
  'category.ecoscorePage.sections.aiAudit.intro':
    'Audit the prompts and responses used to configure the {category} Impact Score.',
  'category.ecoscorePage.seo.title': 'Impact Score for {category}',
  'category.ecoscorePage.seo.description':
    'Impact Score insights for {category}.',
  'category.ecoscorePage.lifecycle.EXTRACTION': 'Extraction',
  'category.ecoscorePage.lifecycle.MANUFACTURING': 'Manufacturing',
  'category.ecoscorePage.lifecycle.TRANSPORTATION': 'Transportation',
  'category.ecoscorePage.lifecycle.USE': 'Use',
  'category.ecoscorePage.lifecycle.END_OF_LIFE': 'End of life',
}

const translate = (key: string, params: Record<string, unknown> = {}) => {
  const template = messages[key] ?? key
  return template.replace(/\{(\w+)\}/g, (_, match) =>
    String(params[match] ?? '')
  )
}

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string, params: Record<string, unknown> = {}) =>
      translate(key, params),
    te: (key: string) => key in messages,
    n: (value: number, options: Intl.NumberFormatOptions) =>
      new Intl.NumberFormat(localeRef.value, options).format(value),
    locale: localeRef,
  }),
}))

const route = {
  params: { categorySlug: 'televisions' },
  path: '/televisions/ecoscore',
  fullPath: '/televisions/ecoscore',
}

mockNuxtImport('useRoute', () => () => route)
mockNuxtImport(
  'useRequestURL',
  () => () => new URL(`https://example.com${route.fullPath}`)
)
mockNuxtImport('useSeoMeta', () => useSeoMetaMock)
mockNuxtImport(
  'createError',
  () => (input: { statusMessage?: string } & Record<string, unknown>) => {
    const error = new Error(input?.statusMessage ?? 'Error')
    Object.assign(error, input)
    return error
  }
)

vi.mock('vuetify', async importOriginal => ({
  ...(await importOriginal<typeof import('vuetify')>()),
  useDisplay: () => ({ mdAndDown }),
}))

vi.mock('~/components/category/CategoryHero.vue', () => ({
  default: defineComponent({
    name: 'CategoryHeroStub',
    props: {
      breadcrumbs: { type: Array, default: () => [] },
      title: { type: String, default: '' },
      sentence: { type: String, default: '' },
      description: { type: String, default: '' },
      image: { type: String, default: '' },
      eyebrow: { type: String, default: '' },
    },
    setup(props) {
      return () =>
        h('header', { class: 'category-hero-stub' }, [
          h(
            'div',
            { 'data-test': 'hero-breadcrumbs' },
            (props.breadcrumbs as Array<{ title?: string }>)
              .map(item => item.title ?? '')
              .join(' / ')
          ),
          h('h1', { class: 'category-hero-stub__title' }, props.title),
          h(
            'p',
            { 'data-test': 'hero-intro' },
            props.sentence || props.description
          ),
        ])
    },
  }),
}))

vi.mock('~/components/shared/ui/StickySectionNavigation.vue', () => ({
  default: defineComponent({
    name: 'StickySectionNavigationStub',
    props: {
      sections: {
        type: Array as () => Array<{ id: string; label: string }>,
        default: () => [],
      },
    },
    emits: ['navigate'],
    setup(props, { emit }) {
      return () =>
        h(
          'nav',
          { class: 'sticky-nav-stub', 'data-test': 'sticky-nav' },
          (props.sections as Array<{ id: string; label: string }>).map(
            section =>
              h(
                'button',
                {
                  type: 'button',
                  class: 'sticky-nav-stub__item',
                  'data-section-id': section.id,
                  onClick: () => emit('navigate', section.id),
                },
                section.label
              )
          )
        )
    },
  }),
}))

vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({ selectCategoryBySlug: selectCategoryBySlugMock }),
}))

const categoryFixture = {
  id: 'tv',
  verticalHomeTitle: 'Televisions',
  verticalHomeUrl: 'televisions',
  verticalMetaTitle: 'TV',
  verticalHomeDescription: 'Find eco responsible televisions.',
  verticalMetaDescription: 'Eco score methodology for televisions.',
  imageMedium: 'https://example.com/images/tv-medium.jpg',
  breadCrumb: [{ title: 'Electronics', link: '/electronics' }],
  impactScoreConfig: {
    criteriasPonderation: {
      POWER: 0.3,
      REPAIRABILITY: 0.2,
      DATA_QUALITY: 0.05,
    },
    audit: {
      mitigations: [],
      criteria: [
        { key: 'POWER', weight: 0.35 },
        { key: 'REPAIRABILITY', weight: 0.25 },
      ],
      sources: [],
    },
  },
  availableImpactScoreCriterias: ['POWER', 'REPAIRABILITY', 'DATA_QUALITY'],
  attributesConfig: {
    configs: [
      {
        key: 'POWER',
        name: 'Energy efficiency',
        icon: 'mdi-flash',
        scoreUtility: 'Helps compare energy consumption.',
        participateInACV: new Set(['USE', 'TRANSPORTATION']),
      },
      {
        key: 'REPAIRABILITY',
        name: 'Repairability index',
        icon: 'mdi-tools',
        scoreUtility: 'Highlights product repair potential.',
        participateInACV: new Set(['MANUFACTURING', 'END_OF_LIFE']),
      },
      {
        key: 'DATA_QUALITY',
        name: 'Data quality',
        scoreUtility: 'Shows confidence level in sourced data.',
        participateInACV: new Set(['EXTRACTION']),
      },
    ],
  },
} as unknown as VerticalConfigFullDto

const vuetifyStubs = {
  NuxtLink: defineComponent({
    name: 'NuxtLinkStub',
    props: { to: { type: [String, Object], default: undefined } },
    setup(_props, { slots }) {
      return () => h('a', { class: 'nuxt-link-stub' }, slots.default?.())
    },
  }),
  'v-container': defineComponent({
    name: 'VContainerStub',
    setup(_props, { slots, attrs }) {
      return () =>
        h('div', { class: 'v-container-stub', ...attrs }, slots.default?.())
    },
  }),
  'v-row': { template: '<div class="v-row-stub"><slot /></div>' },
  'v-col': { template: '<div class="v-col-stub"><slot /></div>' },
  'v-sheet': { template: '<div class="v-sheet-stub"><slot /></div>' },
  'v-card': { template: '<div class="v-card-stub"><slot /></div>' },
  'v-card-text': { template: '<div class="v-card-text-stub"><slot /></div>' },
  'v-card-title': { template: '<div class="v-card-title-stub"><slot /></div>' },
  'v-btn': defineComponent({
    name: 'VBtnStub',
    setup(_props, { slots, attrs }) {
      return () =>
        h(
          'button',
          { class: 'v-btn-stub', type: 'button', ...attrs },
          slots.default?.()
        )
    },
  }),
  'v-icon': defineComponent({
    name: 'VIconStub',
    props: { icon: { type: String, default: '' } },
    setup(props, { slots }) {
      return () =>
        h(
          'i',
          { class: 'v-icon-stub', 'data-icon': props.icon || undefined },
          slots.default?.()
        )
    },
  }),
  'v-avatar': { template: '<div class="v-avatar-stub"><slot /></div>' },
  'v-img': defineComponent({
    name: 'VImgStub',
    props: {
      src: { type: String, default: '' },
      alt: { type: String, default: '' },
    },
    setup(props) {
      return () =>
        h('img', { class: 'v-img-stub', src: props.src, alt: props.alt })
    },
  }),
  'v-table': defineComponent({
    name: 'VTableStub',
    setup(_props, { slots, attrs }) {
      return () =>
        h('table', { class: 'v-table-stub', ...attrs }, slots.default?.())
    },
  }),
  'v-divider': { template: '<hr class="v-divider-stub" />' },
  'v-tooltip': defineComponent({
    name: 'VTooltipStub',
    setup(_props, { slots }) {
      return () =>
        h('div', { class: 'v-tooltip-stub' }, [
          slots.activator?.({ props: {} }),
          slots.default?.(),
        ])
    },
  }),
  'v-skeleton-loader': { template: '<div class="v-skeleton-loader-stub" />' },
}

// Unmounted after each test: a page left mounted keeps its useAsyncData
// entry, which the next mount would reuse instead of fetching again.
const mountedPages: Array<{ unmount: () => void }> = []

const mountPage = async () => {
  const component = (await import('./ecoscore.vue')).default
  const wrapper = await mountSuspended(component, {
    global: {
      stubs: vuetifyStubs,
    },
  })
  mountedPages.push(wrapper)
  return wrapper
}

afterEach(() => {
  mountedPages.splice(0).forEach(wrapper => wrapper.unmount())
})

beforeAll(() => {
  class MockIntersectionObserver {
    callback: IntersectionObserverCallback
    constructor(callback: IntersectionObserverCallback) {
      this.callback = callback
    }
    observe() {}
    unobserve() {}
    disconnect() {}
  }
  // @ts-expect-error override for test environment
  globalThis.IntersectionObserver = MockIntersectionObserver
})

/** `methodPagesV2Enabled`: the page reads it at setup. */
const setNewLayout = (isEnabled: boolean) => {
  const flags = useRuntimeConfig().public as { methodPagesV2Enabled: boolean }
  flags.methodPagesV2Enabled = isEnabled
}

beforeEach(() => {
  setNewLayout(false)
  route.params.categorySlug = 'televisions'
  route.fullPath = '/televisions/ecoscore'
  mdAndDown.value = false
  localeRef.value = 'en-US'
  impactScoreStatsMock.mockReset()
  impactScoreStatsMock.mockResolvedValue({
    verticalId: 'tv',
    methodologyVersion: 2,
    ratedCount: 100,
    notRatedLowCoverageCount: 20,
    notRatedNoCriteriaCount: 5,
    outdatedCount: 0,
    excludedCount: 0,
    coverageByCriterion: { POWER: 90, REPAIRABILITY: 40 },
    realCriteriaCountDistribution: {},
    scoreHistogram: [0, 5, 20, 50, 25],
    scoreBandWidth: 2,
  })
  selectCategoryBySlugMock.mockClear()
  selectCategoryBySlugMock.mockImplementation(async () => categoryFixture)
  brandRankingFetch.mockReset()
  clearNuxtData('category-brand-ranking-tv')
  useSeoMetaMock.mockClear()
  window.scrollTo = vi.fn()
})

describe('Category ecosystem Impact Score page', () => {
  it('renders navigation and category-specific sections', async () => {
    const wrapper = await mountPage()
    await flushPromises()

    expect(selectCategoryBySlugMock).toHaveBeenCalledWith('televisions')

    const breadcrumbText = wrapper.get('[data-test="hero-breadcrumbs"]').text()
    // Same trail as the category page: home, vertical, then the i18n leaf.
    expect(breadcrumbText).toBe('Home / Televisions / Impact Score')

    const navItems = wrapper.findAll('.sticky-nav-stub__item')
    expect(navItems).toHaveLength(4)
    expect(navItems.map(item => item.text())).toEqual([
      'Available criteria',
      'Method',
      'Transparency',
      'AI audit',
    ])
    // No brand criterion active in the category: no brand part section.
    expect(wrapper.find('#category-impact-brand-part').exists()).toBe(false)

    const criteriaCards = wrapper.findAll('[data-test="impact-criteria-card"]')
    expect(criteriaCards).toHaveLength(3)
    expect(criteriaCards[0]!.text()).toContain('Energy efficiency')
    expect(criteriaCards[0]!.text()).toContain('30%')

    const criteriaIcons = wrapper
      .findAll('.category-ecoscore__criteria-card .v-icon-stub')
      .map(icon => icon.attributes('data-icon'))
    expect(criteriaIcons).toContain('mdi-flash')
    expect(criteriaIcons).toContain('mdi-tools')
    expect(criteriaIcons).toContain('mdi-database-check-outline')

    const utilityButtons = wrapper.findAll(
      '.category-ecoscore__criteria-utility-trigger'
    )
    expect(utilityButtons).toHaveLength(3)
    expect(utilityButtons[0]?.attributes('aria-label')).toBe(
      'Display criterion utility'
    )

    expect(impactScoreStatsMock).toHaveBeenCalledOnce()
    expect(wrapper.find('[data-test="impact-method"]').exists()).toBe(true)
    expect(wrapper.findAll('[data-test="coverage"] li')).toHaveLength(3)
    expect(wrapper.findAll('[data-test="distribution"] li')).toHaveLength(5)
    expect(wrapper.find('[data-test="ai-audit-panels"]').exists()).toBe(true)
    expect(wrapper.text()).not.toContain('not yet available')

    expect(wrapper.find('[data-test="ai-yaml"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="ai-json"]').exists()).toBe(false)

    const table = wrapper.get('[data-test="comparison-table"]').text()
    expect(table).toContain('Energy efficiency')
    expect(table).toContain('30%')
    expect(table).toContain('35%')

    const transparencyCards = wrapper.findAll(
      '.category-ecoscore__transparency-card'
    )
    expect(transparencyCards).toHaveLength(2)
    expect(transparencyCards[0]!.text()).toContain('Open-source methodology')
  })

  it('scrolls smoothly to the requested section via sticky navigation', async () => {
    const wrapper = await mountPage()
    await flushPromises()

    const scrollSpy = vi.spyOn(window, 'scrollTo')
    const originalGetElementById = document.getElementById.bind(document)
    vi.spyOn(document, 'getElementById').mockImplementation((id: string) => {
      return (
        originalGetElementById(id) ??
        (wrapper.element.querySelector(`#${id}`) as HTMLElement | null)
      )
    })

    const navItems = wrapper.findAll('.sticky-nav-stub__item')
    // Without the scroll to the top the router makes when the app starts.
    scrollSpy.mockClear()
    await navItems[1]!.trigger('click')

    expect(scrollSpy).toHaveBeenCalled()
    const [firstCall] = scrollSpy.mock.calls
    expect(firstCall?.[0]).toMatchObject({ behavior: 'smooth' })
  })

  it('builds a category-specific SEO title from verticalHomeTitle', async () => {
    const ovensCategory = {
      ...categoryFixture,
      verticalMetaTitle: 'Ovens',
      verticalHomeTitle: 'Cooking appliances',
    } as VerticalConfigFullDto
    const vacuumCategory = {
      ...categoryFixture,
      verticalMetaTitle: null,
      verticalHomeTitle: 'Vacuum cleaners',
    } as unknown as VerticalConfigFullDto

    route.params.categorySlug = 'fours'
    route.fullPath = '/fours/ecoscore'
    selectCategoryBySlugMock.mockResolvedValueOnce(ovensCategory)

    await mountPage()
    await flushPromises()

    const firstSeoPayload = useSeoMetaMock.mock.calls[0]?.[0] as {
      title: () => string
    }
    expect(firstSeoPayload.title()).toBe('Impact Score for Cooking appliances')

    route.params.categorySlug = 'aspirateurs'
    route.fullPath = '/aspirateurs/ecoscore'
    selectCategoryBySlugMock.mockResolvedValueOnce(vacuumCategory)

    await mountPage()
    await flushPromises()

    const secondSeoPayload = useSeoMetaMock.mock.calls[1]?.[0] as {
      title: () => string
    }
    expect(secondSeoPayload.title()).toBe('Impact Score for Vacuum cleaners')
    expect(secondSeoPayload.title()).not.toBe(firstSeoPayload.title())
  })

  it.each([
    {
      state: 'hidden',
      slug: 'laptops',
      enabled: false,
      robots: 'noindex, nofollow',
    },
    { state: 'open', slug: 'ovens', enabled: true, robots: undefined },
  ])(
    'sets the robots meta of a category that is $state',
    async ({ slug, enabled, robots }) => {
      route.params.categorySlug = slug
      route.fullPath = `/${slug}/ecoscore`
      selectCategoryBySlugMock.mockResolvedValueOnce({
        ...categoryFixture,
        verticalHomeUrl: slug,
        enabled,
      } as VerticalConfigFullDto)

      await mountPage()
      await flushPromises()

      // The head is written after a short delay: the canonical tells which page it belongs to.
      await vi.waitFor(() =>
        expect(
          document.head
            .querySelector('link[rel="canonical"]')
            ?.getAttribute('href')
        ).toBe(`https://example.com/${slug}/ecoscore`)
      )
      expect(
        document.head
          .querySelector('meta[name="robots"]')
          ?.getAttribute('content')
      ).toBe(robots)
    }
  )

  it('never mentions an AI audit when the category has none', async () => {
    selectCategoryBySlugMock.mockResolvedValueOnce({
      ...categoryFixture,
      impactScoreConfig: {
        ...categoryFixture.impactScoreConfig,
        methodologyVersion: 2,
        audit: undefined,
      },
    } as unknown as VerticalConfigFullDto)

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.find('#category-impact-ai-audit').exists()).toBe(false)
    expect(
      wrapper.findAll('.sticky-nav-stub__item').map(item => item.text())
    ).toEqual(['Available criteria', 'Method', 'Transparency'])

    const helper = wrapper.get('#category-impact-transparency-table-helper')
    expect(helper.text()).toBe('Coefficients applied by method v2.')
    expect(
      wrapper
        .get('[data-test="comparison-table"]')
        .attributes('aria-describedby')
    ).toBe(helper.attributes('id'))

    const weightsLink = wrapper.get(
      '#category-impact-transparency [data-test="weights-link"]'
    )
    expect(weightsLink.text()).toBe('View the weights on GitHub')
    expect(weightsLink.attributes('href')).toMatch(/\/impactscores\/tv\.yml$/)
    expect(wrapper.text()).not.toMatch(/\bAI\b/)
  })

  it('presents a V2 matrix without the stored V1 audit', async () => {
    const v2Category = {
      ...categoryFixture,
      impactScoreConfig: {
        ...categoryFixture.impactScoreConfig,
        methodologyVersion: 2,
        criteriasPonderation: { POWER_DENSITY: 0.6, REPAIRABILITY: 0.4 },
        audit: {
          mitigations: [
            'Raise DATA_QUALITY because missing criteria are imputed to the mean.',
          ],
          criteria: [
            { key: 'POWER', weight: 0.35 },
            { key: 'DATA_QUALITY', weight: 0.13 },
          ],
          sources: [],
        },
      },
      attributesConfig: {
        configs: [
          ...(categoryFixture.attributesConfig?.configs ?? []),
          {
            key: 'POWER_DENSITY',
            name: 'Power per screen area',
            scoreTitle: 'Power per screen area (SDR)',
            impactBetterIs: 'LOWER',
            scoreUtility: 'Compares a 32-inch and a 75-inch television.',
          },
        ],
      },
    } as unknown as VerticalConfigFullDto
    selectCategoryBySlugMock.mockResolvedValueOnce(v2Category)

    const wrapper = await mountPage()
    await flushPromises()

    const cards = wrapper.findAll('[data-test="impact-criteria-card"]')
    expect(cards.map(card => card.text())).toHaveLength(2)
    expect(wrapper.text()).not.toContain('Data quality')

    const rows = wrapper.findAll('[data-test="criteria-table"] tbody tr')
    expect(rows).toHaveLength(2)
    expect(rows[0]!.text()).toContain('Power per screen area (SDR)')
    expect(rows[0]!.text()).toContain(
      'Compares a 32-inch and a 75-inch television.'
    )

    const table = wrapper.get('[data-test="comparison-table"]')
    expect(table.findAll('thead th')).toHaveLength(2)
    expect(table.text()).not.toContain('35%')

    expect(wrapper.find('[data-test="ai-audit-panels"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="ai-json"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="ai-audit-v1-history"]').exists()).toBe(
      true
    )

    expect(wrapper.get('[data-test="ai-audit-v1-text"]').text()).toBe(
      'This AI audit set up the V1 matrix.'
    )

    expect(wrapper.text()).toContain('View the criteria on GitHub')
    expect(wrapper.get('[data-test="ai-audit-v1-history"]').text()).toContain(
      'View the weights and the V1 AI audit on GitHub'
    )
    expect(wrapper.find('#category-impact-ai-audit').exists()).toBe(true)
    expect(
      wrapper.findAll('.sticky-nav-stub__item').map(item => item.text())
    ).toContain('AI audit')
    expect(
      wrapper.get('#category-impact-transparency-table-helper').text()
    ).toBe('Coefficients applied by method v2. The AI proposal covered V1.')
    expect(wrapper.find('[data-test="weights-link"]').exists()).toBe(false)

    const text = wrapper.text()
    for (const forbidden of ['POWER_DENSITY', 'DATA_QUALITY', 'imputed']) {
      expect(text).not.toContain(forbidden)
    }
  })

  it('adds the brand part section while a brand criterion is active', async () => {
    selectCategoryBySlugMock.mockResolvedValueOnce({
      ...categoryFixture,
      impactScoreConfig: {
        ...categoryFixture.impactScoreConfig,
        methodologyVersion: 2,
        brandCriteriaEnabled: true,
        brandCriteria: [
          {
            criterion: 'BRAND_RELIABILITY',
            source: 'FNAC_DARTY_SERVICE_BAROMETER',
            edition: '2026',
            publishedAt: '2026-10-08',
            url: 'https://www.darty.com/barometre-sav',
            weight: 0.05,
          },
        ],
      },
    } as unknown as VerticalConfigFullDto)

    const wrapper = await mountPage()
    await flushPromises()

    expect(
      wrapper.findAll('.sticky-nav-stub__item').map(item => item.text())
    ).toEqual([
      'Available criteria',
      'Method',
      'Brand part',
      'Transparency',
      'AI audit',
    ])
    const section = wrapper.get('#category-impact-brand-part')
    expect(section.get('h2').text()).toBe('Brand part of the ImpactScore')
    expect(
      section.find('[data-test="category-brand-part-source"]').exists()
    ).toBe(true)
  })

  describe('one name and one weight per criterion (GOU-5337)', () => {
    // Washing machines on 2026-12-26: 98 % when each weight is rounded alone.
    const WEIGHTS: Record<string, number> = {
      WATER_CONSUMPTION: 0.2045455,
      WARRANTY: 0.1136364,
      ENERGY_EFFICIENCY_INDEX: 0.25,
      NOISE_LEVEL: 0.0340909,
      POWER_CONSUMPTION_OFF: 0.0227273,
      BRAND_RELIABILITY: 0.0340909,
      REPAIRABILITY_OR_DURABILITY_INDEX: 0.1363636,
      CLASSE_ENERGY: 0.2045455,
    }

    const mockWashingMachines = () =>
      selectCategoryBySlugMock.mockResolvedValueOnce({
        ...categoryFixture,
        verticalHomeTitle: 'Washing Machines',
        impactScoreConfig: {
          methodologyVersion: 2,
          criteriasPonderation: WEIGHTS,
        },
        availableImpactScoreCriterias: ['ENERGY_EFFICIENCY_INDEX'],
        attributesConfig: {
          configs: Object.keys(WEIGHTS)
            .filter(key => key !== 'BRAND_RELIABILITY')
            .map(key => ({
              key,
              name: `Attribute ${key}`,
              scoreTitle: `Criterion ${key}`,
              scoreDescription: `Description of ${key}`,
            })),
        },
      } as unknown as VerticalConfigFullDto)

    const NAMES = Object.keys(WEIGHTS)
      .map(key =>
        key === 'BRAND_RELIABILITY' ? 'Brand reliability' : `Criterion ${key}`
      )
      .sort()

    /** Name and weight of each row, whatever the block. */
    const readRows = (
      wrapper: Awaited<ReturnType<typeof mountPage>>,
      [row, name, weight]: readonly [string, string, string]
    ) =>
      Object.fromEntries(
        wrapper
          .findAll(row)
          .map(item => [item.get(name).text(), item.get(weight).text()])
      )

    it.each([
      {
        isNewLayout: false,
        criteria: [
          '[data-test="impact-criteria-card"]',
          'h3',
          '.category-ecoscore__criteria-coefficient',
        ],
      },
      {
        isNewLayout: true,
        criteria: [
          '[data-test="impact-criteria-row"]',
          'th',
          '.impact-criteria-table__weight',
        ],
      },
    ] as const)(
      'shows the same names and a total of 100 % in the three places, new layout $isNewLayout',
      async ({ isNewLayout, criteria }) => {
        setNewLayout(isNewLayout)
        mockWashingMachines()

        const wrapper = await mountPage()
        await flushPromises()

        const shown = readRows(wrapper, criteria)
        expect(Object.keys(shown).sort()).toEqual(NAMES)
        expect(
          Object.values(shown).reduce(
            (total, label) => total + Number.parseInt(label, 10),
            0
          )
        ).toBe(100)
        expect(
          readRows(wrapper, [
            '[data-test="criteria-table"] tbody tr',
            'th',
            'td',
          ])
        ).toEqual(shown)
        expect(
          readRows(wrapper, [
            '[data-test="comparison-table"] tbody tr',
            'th',
            'td',
          ])
        ).toEqual(shown)
        expect(wrapper.text()).not.toContain('Attribute ')
      }
    )

    it('names the score in the title and lists the criteria from the heaviest, new layout on', async () => {
      setNewLayout(true)
      mockWashingMachines()

      const wrapper = await mountPage()
      await flushPromises()

      expect(wrapper.get('h1').text()).toBe('Impact Score for washing machines')
      expect(wrapper.get('[data-test="hero-intro"]').text()).toBe(
        'What makes the score of washing machines.'
      )
      expect(wrapper.get('#category-impact-criteria h2').text()).toBe(
        'Score criteria'
      )
      expect(wrapper.get('.sticky-nav-stub__item').text()).toBe(
        'Score criteria'
      )
      expect(wrapper.find('[data-test="impact-criteria-card"]').exists()).toBe(
        false
      )

      const table = wrapper.get('[data-test="impact-criteria-table"]')
      expect(table.find('caption').exists()).toBe(true)
      expect(
        table.findAll('thead th').map(cell => cell.attributes('scope'))
      ).toEqual(['col', 'col', 'col'])
      const rows = table.findAll('tbody tr')
      expect(rows[0]!.get('th[scope="row"]').text()).toBe(
        'Criterion ENERGY_EFFICIENCY_INDEX'
      )
      expect(rows[0]!.text()).toContain(
        'Description of ENERGY_EFFICIENCY_INDEX'
      )
      const weights = rows.map(row =>
        Number.parseInt(row.get('.impact-criteria-table__weight').text(), 10)
      )
      expect(weights).toEqual([...weights].sort((a, b) => b - a))
      expect(
        rows[0]!.get('.impact-criteria-table__bar').attributes('style')
      ).toContain('width: 100%')
    })

    it('keeps the former title and intro with the flag off', async () => {
      const wrapper = await mountPage()
      await flushPromises()

      expect(wrapper.get('h1').text()).toBe('Televisions')
      expect(wrapper.get('[data-test="hero-intro"]').text()).toBe(
        'Find eco responsible televisions.'
      )
      expect(wrapper.find('[data-test="impact-criteria-table"]').exists()).toBe(
        false
      )
    })
  })

  describe('brands rated in the category (GOU-4664)', () => {
    const RANKING: BrandRankingDto = {
      verticalId: 'tv',
      verticalName: 'Televisions',
      verticalHomeUrl: 'televisions',
      ratedProductCount: 4349,
      verticalAverage: 11.02,
      minRatedProducts: 5,
      brands: [
        {
          slug: 'samsung',
          name: 'SAMSUNG',
          average: 12.4,
          productCount: 412,
          rank: 1,
        },
        { slug: 'lg', name: 'LG', average: 12.1, productCount: 120, rank: 2 },
        // Empty slug from front-api: the brand stays as text, without link.
        { slug: '', name: '+++', average: 11.1, productCount: 6, rank: 3 },
      ],
    }

    const linkTargets = (wrapper: Awaited<ReturnType<typeof mountPage>>) =>
      wrapper
        .get('#category-impact-brands')
        .findAllComponents({ name: 'NuxtLinkStub' })
        .map((link: VueWrapper) => (link.props() as { to?: unknown }).to)

    it('links each brand to its page through the slug of the API only', async () => {
      brandRankingFetch.mockReturnValue(RANKING)

      const wrapper = await mountPage()
      await flushPromises()

      expect(brandRankingFetch).toHaveBeenCalledWith({ verticalId: 'tv' })
      expect(
        wrapper.findAll('.sticky-nav-stub__item').map(item => item.text())
      ).toEqual([
        'Available criteria',
        'Method',
        'Rated brands',
        'Transparency',
        'AI audit',
      ])
      const section = wrapper.get('#category-impact-brands')
      expect(section.get('h2').text()).toBe('Brands rated in this category')
      expect(
        section.findAll('[data-test="category-brand-ranking-item"]')
      ).toHaveLength(3)

      const targets = linkTargets(wrapper)
      expect(targets).toEqual(['/marques/samsung', '/marques/lg'])
      const apiSlugs = RANKING.brands!.map(entry => entry.slug).filter(Boolean)
      for (const target of targets) {
        expect(apiSlugs.map(slug => `/marques/${slug}`)).toContain(target)
      }
    })

    it('hides the block when front-api has no ranking for the category', async () => {
      brandRankingFetch.mockImplementation(() => {
        throw createH3Error({ statusCode: 404, statusMessage: 'Not Found' })
      })

      const wrapper = await mountPage()
      await flushPromises()

      expect(brandRankingFetch).toHaveBeenCalled()
      expect(wrapper.find('#category-impact-brands').exists()).toBe(false)
      expect(wrapper.findAll('.sticky-nav-stub__item')).toHaveLength(4)
    })

    it('hides the block after a single call when front-api is too slow', async () => {
      brandRankingFetch.mockClear()
      brandRankingFetch.mockImplementation(() => {
        throw createH3Error({ statusCode: 503, statusMessage: 'TIMEOUT' })
      })

      const wrapper = await mountPage()
      await flushPromises()

      expect(brandRankingFetch).toHaveBeenCalledOnce()
      expect(wrapper.find('#category-impact-brands').exists()).toBe(false)
    })

    // The HTML without the block is cached unless its own render is the one marked as degraded.
    it('marks its own render as degraded when another one starts meanwhile', async () => {
      brandRankingFetch.mockImplementation(() => {
        throw createH3Error({ statusCode: 503, statusMessage: 'TIMEOUT' })
      })
      const nuxtApp = useNuxtApp()
      const initialFetch = nuxtApp.$fetch
      const initialGlobalFetch = globalThis.$fetch
      const ownContext: Record<string, unknown> = {}
      const otherContext: Record<string, unknown> = {}
      const startRender = (context: Record<string, unknown>) => {
        const renderFetch = createCsrfFetch({
          isServer: true,
          readCookie: () => null,
          writeCookie: () => {},
          getServerContext: () => context,
          getServerHost: () => undefined,
        }) as typeof globalThis.$fetch
        globalThis.$fetch = renderFetch
        return renderFetch
      }

      try {
        nuxtApp.$fetch = startRender(ownContext)
        selectCategoryBySlugMock.mockImplementationOnce(async () => {
          startRender(otherContext)
          return categoryFixture
        })

        const wrapper = await mountPage()
        await flushPromises()

        expect(wrapper.find('#category-impact-brands').exists()).toBe(false)
        expect(ownContext[HTML_CACHE_DEGRADED_CONTEXT_KEY]).toBe(true)
        expect(otherContext).toEqual({})
      } finally {
        nuxtApp.$fetch = initialFetch
        globalThis.$fetch = initialGlobalFetch
      }
    })

    it('hides the block when no ranked brand has a page', async () => {
      brandRankingFetch.mockReturnValue({
        ...RANKING,
        brands: [{ slug: '', name: '+++', average: 11.1, rank: 1 }],
      })

      const wrapper = await mountPage()
      await flushPromises()

      expect(wrapper.find('#category-impact-brands').exists()).toBe(false)
    })
  })
})
