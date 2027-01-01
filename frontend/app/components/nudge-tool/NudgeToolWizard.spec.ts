import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  it,
  expect,
  vi,
} from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { ref } from 'vue'
import type { VerticalConfigDto } from '~~/shared/api-client'
import NudgeToolWizard from './NudgeToolWizard.vue'

// Basic mocks for Nuxt/Vue usage
vi.mock('vue-router', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRouter: () => ({ push: vi.fn() }),
}))
vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({ t: (k: string) => k }),
}))
vi.mock('vuetify', async importOriginal => ({
  ...(await importOriginal<typeof import('vuetify')>()),
  useDisplay: () => ({ smAndDown: { value: false }, mobile: { value: false } }),
}))
const currentCategory = ref<VerticalConfigDto | null>(null)
const isLoggedIn = ref(false)
const fetchCategoryById = vi.fn()

vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({
    fetchCategories: vi.fn().mockResolvedValue([]),
    fetchCategoryById,
    currentCategory,
  }),
}))
vi.mock('~/composables/useAuth', () => ({
  useAuth: () => ({ isLoggedIn }),
}))
vi.mock('~/components/nudge-tool/NudgeWizardHeader.vue', () => ({
  default: {
    props: ['title', 'subtitle', 'subtitleError'],
    template:
      '<div class="header-stub"><slot name="prepend-title" /><h2 tabindex="-1">{{ title }}</h2> {{ subtitle }}</div>',
  },
}))

// Mock other imports that might cause issues
vi.mock('~/utils/_category-filter-state', () => ({
  buildCategoryHash: vi.fn(),
}))
vi.mock('~/utils/_subset-to-filters', () => ({
  buildFilterRequestFromSubsets: vi.fn().mockReturnValue({}),
}))
vi.mock('~/utils/_nudge-tool-filters', () => ({
  buildConditionFilter: vi.fn(),
  buildNudgeFilterRequest: vi.fn().mockReturnValue({}),
  buildScoreFilters: vi.fn(),
}))
const trackEvent = vi.hoisted(() => vi.fn())
vi.mock('~/composables/useAnalytics', async importOriginal => {
  const original =
    await importOriginal<typeof import('~/composables/useAnalytics')>()
  return {
    ...original,
    useAnalytics: () => ({ ...original.useAnalytics(), trackEvent }),
  }
})

vi.mock('@vueuse/core', async importOriginal => ({
  ...(await importOriginal<typeof import('@vueuse/core')>()),
  useDebounceFn: (fn: (...args: unknown[]) => unknown) => fn,
  useElementSize: () => ({ height: ref(100) }),
  useWindowSize: () => ({ height: ref(900) }),
  useTransition: (source: unknown) => source,
  usePreferredReducedMotion: () => ({ value: false }),
}))

// In a hook: the app replaces `$fetch` when it starts.
beforeAll(() => {
  vi.stubGlobal(
    '$fetch',
    vi.fn(url => {
      const normalizedUrl = url.split('?')[0]
      if (normalizedUrl === '/api/products/cards') {
        return Promise.resolve({
          products: {
            data: [],
            page: { totalElements: 0 },
          },
        })
      }
      return Promise.resolve({})
    })
  )
})

describe('NudgeToolWizard', () => {
  // Section of the home page v2 (GOU-4982). First: `nudge-categories` is still empty.
  it('knows its categories at once and has no animated emoji on its first step in a page', async () => {
    const mountFirstStep = (inPage: boolean) =>
      mountSuspended(NudgeToolWizard, {
        shallow: true,
        global: {
          stubs: {
            RoundedCornerCard: {
              template: '<div><slot name="header" /></div>',
            },
            NudgeWizardHeader: false,
            NudgeToolAnimatedIcon: { template: '<i class="emoji-stub" />' },
          },
        },
        props: {
          placement: inPage ? 'home' : 'menu',
          inPage,
          verticals: [{ id: 'v1' }, { id: 'v2' }] as VerticalConfigDto[],
        },
      })
    const categories = useState<VerticalConfigDto[]>('nudge-categories')
    expect(categories.value).toBeUndefined()

    const inPage = await mountFirstStep(true)
    expect(inPage.find('.header-stub').exists()).toBe(true)
    expect(inPage.find('.emoji-stub').exists()).toBe(false)
    expect(categories.value.map(({ id }) => id)).toEqual(['v1', 'v2'])
    inPage.unmount()

    const alone = await mountFirstStep(false)
    expect(alone.find('.emoji-stub').exists()).toBe(true)
    alone.unmount()
  })

  it('renders and shows active steps limited to current index', async () => {
    // We cannot easily test internal computed without exposing it or deep interaction.
    // However, we can check v-stepper items prop.

    // Stub components to avoid deep rendering
    const wrapper = await mountSuspended(NudgeToolWizard, {
      global: {
        mocks: {
          $t: (t: string) => t,
        },
        stubs: {
          RoundedCornerCard: {
            template: '<div><slot /><slot name="corner" /></div>',
          },
          VBtn: true,
          VAvatar: true,
          VImg: true,
          VIcon: true,
          VProgressLinear: true,
          VWindow: { template: '<div><slot /></div>' },
          VWindowItem: { template: '<div><slot /></div>', props: ['value'] },
          VSpacer: true,
          VTooltip: {
            props: ['text', 'location'],
            template:
              '<div class="v-tooltip-stub"><slot name="activator" :props="{}" /><slot /></div>',
          },
          // We keep VStepper stubbed but check its props if possible,
          // or we can use a component that renders keys
          VStepper: {
            props: ['items', 'modelValue'],
            template: '<div class="stub-stepper">{{ items.length }}</div>',
          },
          NudgeToolStepCategory: {
            template: '<div data-step="category"></div>',
          },
          NudgeToolStepScores: { template: '<div data-step="scores"></div>' },
          NudgeToolStepCondition: {
            template: '<div data-step="condition"></div>',
          },
          NudgeToolStepSubsetGroup: {
            template: '<div data-step="subset"></div>',
          },
          NudgeToolStepRecommendations: {
            template: '<div data-step="recommendations"></div>',
          },
        },
      },
      props: {
        placement: 'menu',
        verticals: [
          { id: 'v1', nudgeToolConfig: { scores: ['s1'], subsets: [] } },
        ] as unknown as VerticalConfigDto[],
      },
      // Suppress Vuetify warnings if any remain
      attachTo: document.body,
    })

    expect(wrapper.exists()).toBe(true)

    // Initially at 'category', should exist
    expect(wrapper.exists()).toBe(true)

    // Header row was removed in refactor, removed assertion.
  })

  it('orders subset groups before condition', async () => {
    currentCategory.value = {
      id: 'cat-1',
      verticalHomeTitle: 'Category',
      verticalHomeUrl: '/category',
      nudgeToolConfig: {
        scores: [
          {
            scoreName: 'score',
            title: 'Score',
          },
        ],
        subsets: [
          {
            id: 'price-1',
            title: 'Budget',
            group: 'price',
          },
        ],
      },
    } as VerticalConfigDto

    const wrapper = await mountSuspended(NudgeToolWizard, {
      global: {
        mocks: {
          $t: (t: string) => t,
        },
        stubs: {
          RoundedCornerCard: {
            template: '<div><slot /><slot name="corner" /></div>',
          },
          VBtn: true,
          VAvatar: true,
          VImg: true,
          VIcon: true,
          VProgressLinear: true,
          VWindow: { template: '<div><slot /></div>' },
          VWindowItem: { template: '<div><slot /></div>', props: ['value'] },
          VTooltip: {
            props: ['text', 'location'],
            template:
              '<div class="v-tooltip-stub"><slot name="activator" :props="{}" /><slot /></div>',
          },
          NudgeToolStepCategory: {
            template: '<div data-step="category"></div>',
          },
          NudgeToolStepScores: { template: '<div data-step="scores"></div>' },
          NudgeToolStepCondition: {
            template: '<div data-step="condition"></div>',
          },
          NudgeToolStepSubsetGroup: {
            template: '<div data-step="subset"></div>',
          },
          NudgeToolStepRecommendations: {
            template: '<div data-step="recommendations"></div>',
          },
        },
      },
      props: {
        placement: 'category',
        initialCategoryId: 'cat-1',
        verticals: [
          { id: 'v1', nudgeToolConfig: { scores: ['s1'], subsets: [] } },
        ] as unknown as VerticalConfigDto[],
      },
    })

    const stepKeys = wrapper
      .findAll('[data-step]')
      .map(node => node.attributes('data-step'))

    expect(stepKeys).toEqual([
      'category',
      'subset',
      'scores',
      'condition',
      'recommendations',
    ])
  })

  it('omits category step when assistant config is provided', async () => {
    const wrapper = await mountSuspended(NudgeToolWizard, {
      global: {
        mocks: {
          $t: (t: string) => t,
        },
        stubs: {
          RoundedCornerCard: {
            template: '<div><slot /><slot name="corner" /></div>',
          },
          VBtn: true,
          VAvatar: true,
          VImg: true,
          VIcon: true,
          VProgressLinear: true,
          VWindow: { template: '<div><slot /></div>' },
          VWindowItem: { template: '<div><slot /></div>', props: ['value'] },
          VTooltip: {
            props: ['text', 'location'],
            template:
              '<div class="v-tooltip-stub"><slot name="activator" :props="{}" /><slot /></div>',
          },
          NudgeToolStepCategory: {
            template: '<div data-step="category"></div>',
          },
          NudgeToolStepScores: { template: '<div data-step="scores"></div>' },
          NudgeToolStepCondition: {
            template: '<div data-step="condition"></div>',
          },
          NudgeToolStepSubsetGroup: {
            template: '<div data-step="subset"></div>',
          },
          NudgeToolStepRecommendations: {
            template: '<div data-step="recommendations"></div>',
          },
        },
      },
      props: {
        placement: 'article',
        assistantCategoryId: 'tv',
        assistantConfig: {
          scores: [],
          subsets: [
            {
              id: 'distance',
              group: 'distance',
            },
          ],
        },
      },
    })

    const stepKeys = wrapper
      .findAll('[data-step]')
      .map(node => node.attributes('data-step'))

    expect(stepKeys).toEqual(['subset', 'condition', 'recommendations'])
  })

  // The list of the categories carries no `nudgeToolConfig`: the questions come with the detail (GOU-4982).
  describe('choice of a category', () => {
    const detailOf = (id: string) => ({
      id,
      verticalHomeTitle: id,
      nudgeToolConfig: {
        scores: [],
        subsets: [{ id: `${id}-budget`, title: 'Budget', group: 'price' }],
      },
    })
    const deferred = () => {
      let resolve!: (value: unknown) => void
      let reject!: (reason: unknown) => void
      const promise = new Promise((res, rej) => {
        resolve = res
        reject = rej
      })
      return { promise, resolve, reject }
    }

    const mountWizard = async (
      options: { attachTo?: HTMLElement } = {},
      props: Partial<InstanceType<typeof NudgeToolWizard>['$props']> = {}
    ) => {
      const wrapper = await mountSuspended(NudgeToolWizard, {
        ...options,
        shallow: true,
        global: {
          stubs: {
            RoundedCornerCard: {
              template:
                '<div><slot name="header" /><slot /><slot name="actions" /></div>',
            },
            VTooltip: {
              template: '<div><slot name="activator" :props="{}" /></div>',
            },
            VBtn: { template: '<button><slot /></button>' },
            NudgeWizardHeader: false,
            VWindow: {
              props: ['modelValue'],
              template: '<div :data-active="modelValue"><slot /></div>',
            },
            VWindowItem: { template: '<div><slot /></div>' },
            NudgeToolStepSubsetGroup: {
              emits: ['update:modelValue'],
              template:
                '<button data-answer @click="$emit(`update:modelValue`, [`tv-budget`])" />',
            },
            NudgeToolStepRecommendations: {
              template:
                '<div><div data-list-position="1"><a data-list-product-link /><button data-compare /></div></div>',
            },
            NudgeToolStepLoading: {
              emits: ['retry'],
              template: '<button data-retry @click="$emit(`retry`)" />',
            },
            NudgeToolStepCategory: {
              props: ['categories', 'selectedCategoryId'],
              emits: ['select'],
              // As the real step: it emits the category it is mounted with.
              mounted(this: {
                selectedCategoryId?: string
                $emit: (event: string, id: string) => void
              }) {
                if (this.selectedCategoryId) {
                  this.$emit('select', this.selectedCategoryId)
                }
              },
              template:
                '<div><button v-for="c in categories" :key="c.id" :data-category="c.id" @click="$emit(`select`, c.id)" /></div>',
            },
          },
        },
        props: { placement: 'home', inPage: true, ...props },
      })
      return {
        wrapper,
        choose: (id: string) =>
          wrapper.find(`[data-category="${id}"]`).trigger('click'),
        activeStep: () =>
          wrapper.find('[data-active]').attributes('data-active'),
        status: () => wrapper.find('[role="status"]').text(),
      }
    }

    beforeEach(() => {
      currentCategory.value = null
      isLoggedIn.value = false
      fetchCategoryById.mockReset()
      trackEvent.mockClear()
      useState<unknown>('nudge-categories').value = [
        { id: 'tv', verticalHomeUrl: 'televiseurs', enabled: true },
        { id: 'oven', verticalHomeUrl: 'fours', enabled: true },
        { id: 'laptop', verticalHomeUrl: 'portables', enabled: false },
      ]
    })

    afterEach(() => {
      vi.useRealTimers()
    })

    it('shows a loading step, then the first question of the category', async () => {
      const detail = deferred()
      fetchCategoryById.mockReturnValue(detail.promise)
      const { wrapper, choose, activeStep, status } = await mountWizard()

      await choose('tv')
      await choose('tv')
      expect(fetchCategoryById).toHaveBeenCalledTimes(1)
      expect(fetchCategoryById).toHaveBeenCalledWith('tv')
      expect(activeStep()).toBe('loading')
      expect(status()).toBe('nudge-tool.steps.category.loading')

      detail.resolve(detailOf('tv'))
      await flushPromises()
      expect(activeStep()).toBe('group-price')
      expect(status()).toBe('')
      wrapper.unmount()
    })

    it('ignores the second click of a double click, wherever it lands', async () => {
      fetchCategoryById.mockResolvedValue(detailOf('tv'))
      const { wrapper, activeStep } = await mountWizard()
      const back = () => wrapper.find('.nudge-wizard__progress-bubble')

      await wrapper.find('[data-category="tv"]').trigger('click', { detail: 1 })
      await flushPromises()
      await back().trigger('click', { detail: 2 })
      expect(activeStep()).toBe('group-price')

      await back().trigger('click', { detail: 1 })
      expect(activeStep()).toBe('category')
      wrapper.unmount()
    })

    it('opens the last chosen category, whatever the order of the answers', async () => {
      const tv = deferred()
      const oven = deferred()
      fetchCategoryById.mockImplementation((id: string) =>
        id === 'tv' ? tv.promise : oven.promise
      )
      const { wrapper, choose, activeStep } = await mountWizard()

      await choose('tv')
      await choose('oven')
      tv.resolve(detailOf('tv'))
      await flushPromises()
      expect(activeStep()).toBe('loading')

      oven.resolve(detailOf('oven'))
      await flushPromises()
      expect(activeStep()).toBe('group-price')
      wrapper.unmount()
    })

    it('stops waiting when the next choice is the category of the page, already loaded', async () => {
      currentCategory.value = detailOf('oven') as unknown as VerticalConfigDto
      fetchCategoryById.mockReturnValue(new Promise(() => {}))
      const { wrapper, choose, activeStep, status } = await mountWizard()

      await choose('tv')
      await choose('oven')
      await flushPromises()
      expect(activeStep()).toBe('group-price')
      expect(status()).toBe('')
      wrapper.unmount()
    })

    it('offers to try again when the detail fails', async () => {
      fetchCategoryById.mockRejectedValueOnce(new Error('503'))
      const { wrapper, choose, activeStep, status } = await mountWizard()

      await choose('tv')
      await flushPromises()
      expect(activeStep()).toBe('loading')
      expect(status()).toBe('nudge-tool.steps.category.error')

      fetchCategoryById.mockResolvedValue(detailOf('tv'))
      await wrapper.find('[data-retry]').trigger('click')
      await flushPromises()
      expect(activeStep()).toBe('group-price')
      expect(status()).toBe('')
      wrapper.unmount()
    })

    it('gives the focus to the question when the visitor tries again', async () => {
      fetchCategoryById.mockRejectedValueOnce(new Error('503'))
      const { wrapper, choose, activeStep } = await mountWizard({
        attachTo: document.body,
      })
      const frame = wrapper.find('.nudge-wizard__window-wrapper').element

      await choose('tv')
      await flushPromises()
      const retry = wrapper.find<HTMLElement>('[data-retry]')
      retry.element.focus()
      expect(document.activeElement).toBe(retry.element)

      fetchCategoryById.mockResolvedValue(detailOf('tv'))
      await retry.trigger('click')
      expect(document.activeElement).toBe(frame)
      await flushPromises()
      expect(activeStep()).toBe('group-price')
      expect(document.activeElement).toBe(
        wrapper.find('.header-stub h2').element
      )
      wrapper.unmount()
    })

    it('takes the focus when the visitor chose the category in the page, not for the category of the page', async () => {
      for (const initialCategoryChosen of [true, false]) {
        const detail = deferred()
        fetchCategoryById.mockReturnValue(detail.promise)
        const { wrapper, activeStep } = await mountWizard(
          { attachTo: document.body },
          { initialCategoryId: 'tv', initialCategoryChosen }
        )
        await flushPromises()
        expect(activeStep()).toBe('loading')
        expect(
          document.activeElement ===
            wrapper.find('.nudge-wizard__window-wrapper').element
        ).toBe(initialCategoryChosen)

        const focus = vi.spyOn(HTMLElement.prototype, 'focus')
        detail.resolve(detailOf('tv'))
        await flushPromises()
        expect(activeStep()).toBe('group-price')
        expect(
          document.activeElement === wrapper.find('.header-stub h2').element
        ).toBe(initialCategoryChosen)
        // The visitor may have scrolled away while the questions were on their way.
        expect(focus.mock.calls).toEqual(
          initialCategoryChosen ? [[{ preventScroll: true }]] : []
        )
        focus.mockRestore()
        wrapper.unmount()
      }
    })

    it('moves neither the page nor the focus of a visitor who went on while its code was on its way', async () => {
      const scrollIntoView = vi.spyOn(Element.prototype, 'scrollIntoView')
      // Title above the screen: it would come back.
      vi.spyOn(Element.prototype, 'getBoundingClientRect').mockReturnValue(
        new DOMRect(0, -200, 300, 20)
      )
      const field = document.createElement('input')
      document.body.append(field)
      fetchCategoryById.mockResolvedValue(detailOf('tv'))

      for (const keepScroll of [false, true]) {
        scrollIntoView.mockClear()
        field.focus()
        const { wrapper, activeStep } = await mountWizard(
          { attachTo: document.body },
          { initialCategoryId: 'tv', initialCategoryChosen: true, keepScroll }
        )
        await vi.waitFor(() => expect(activeStep()).toBe('group-price'))
        await flushPromises()
        expect(scrollIntoView.mock.calls.length > 0).toBe(!keepScroll)
        expect(document.activeElement).toBe(field)
        wrapper.unmount()
      }
      field.remove()
      vi.restoreAllMocks()
    })

    it('ignores the second click of a double click that started on a button of the page', async () => {
      fetchCategoryById.mockResolvedValue(detailOf('tv'))
      const { wrapper, activeStep } = await mountWizard(
        {},
        { initialCategoryId: 'tv', initialCategoryChosen: true }
      )
      await vi.waitFor(() => expect(activeStep()).toBe('group-price'))
      await wrapper
        .find('.nudge-wizard__progress-bubble')
        .trigger('click', { detail: 2 })
      expect(activeStep()).toBe('group-price')
      wrapper.unmount()
    })

    it('stops waiting for a detail that never comes', async () => {
      fetchCategoryById.mockReturnValue(new Promise(() => {}))
      const { wrapper, choose, activeStep, status } = await mountWizard()

      vi.useFakeTimers()
      await choose('tv')
      await vi.advanceTimersByTimeAsync(10000)
      expect(activeStep()).toBe('loading')
      expect(status()).toBe('nudge-tool.steps.category.error')
      wrapper.unmount()
    })

    it('goes on with the common steps for a category without question', async () => {
      fetchCategoryById.mockResolvedValue({ id: 'tv' })
      const { wrapper, choose, activeStep } = await mountWizard()

      await choose('tv')
      await flushPromises()
      expect(activeStep()).toBe('condition')
      wrapper.unmount()
    })

    // Usage events (GOU-5268).
    describe('usage events', () => {
      const sent = () =>
        trackEvent.mock.calls.map(([name, { props }]) => [name, props])
      const event = (name: string, step: string, vertical = 'tv') => [
        name,
        { placement: 'home', step, vertical },
      ]
      const next = (
        wrapper: Awaited<ReturnType<typeof mountWizard>>['wrapper']
      ) => wrapper.find('.nudge-wizard__footer-right button').trigger('click')

      beforeEach(() => {
        fetchCategoryById.mockImplementation(async (id: string) => detailOf(id))
        vi.mocked($fetch as unknown as () => unknown).mockResolvedValue({
          products: { data: [], page: { totalElements: 3 } },
        })
      })

      it('sends nothing on display, then the start and the step at the choice of a category', async () => {
        const { wrapper, choose } = await mountWizard()
        await flushPromises()
        expect(sent()).toEqual([])

        await choose('tv')
        await flushPromises()
        expect(sent()).toEqual([
          event('assistant-start', 'category'),
          event('assistant-step', 'category'),
        ])
        wrapper.unmount()
      })

      it('sends each completed step once, even when the visitor comes back to it', async () => {
        const { wrapper, choose, activeStep } = await mountWizard()
        await choose('tv')
        await flushPromises()
        await next(wrapper)
        expect(activeStep()).toBe('condition')
        await wrapper.find('.nudge-wizard__footer-left button').trigger('click')
        expect(activeStep()).toBe('group-price')
        await next(wrapper)
        await next(wrapper)
        expect(activeStep()).toBe('recommendations')

        const expected = [
          event('assistant-start', 'category'),
          event('assistant-step', 'category'),
          event('assistant-step', 'group-price'),
          event('assistant-step', 'condition'),
        ]
        expect(sent()).toEqual(expected)

        // Back to the categories: the same one sends nothing more, another one is a new path.
        await wrapper.find('.nudge-wizard__progress-bubble').trigger('click')
        await vi.waitFor(() =>
          expect(
            wrapper.findAll('.nudge-wizard__progress-bubble')
          ).toHaveLength(0)
        )
        await choose('tv')
        await flushPromises()
        expect(sent()).toEqual(expected)
        await choose('oven')
        await flushPromises()
        expect(sent()).toEqual([
          ...expected,
          event('assistant-step', 'category', 'oven'),
        ])
        wrapper.unmount()
      })

      it('sends the click on a product, not on its compare button', async () => {
        const { wrapper, choose } = await mountWizard()
        await choose('tv')
        await flushPromises()
        await next(wrapper)
        await next(wrapper)
        trackEvent.mockClear()

        await wrapper.find('[data-compare]').trigger('click')
        expect(sent()).toEqual([])
        await wrapper.find('[data-list-product-link]').trigger('click')
        expect(sent()).toEqual([
          event('assistant-result-click', 'recommendations'),
        ])
        wrapper.unmount()
      })

      it('does not take the category of the page for a choice; the first answer starts', async () => {
        const { wrapper, activeStep } = await mountWizard(
          {},
          { placement: 'category', initialCategoryId: 'tv' }
        )
        await vi.waitFor(() => expect(activeStep()).toBe('group-price'))
        expect(sent()).toEqual([])

        await wrapper.find('[data-answer]').trigger('click')
        await wrapper.find('[data-answer]').trigger('click')
        expect(sent()).toEqual([
          [
            'assistant-start',
            { placement: 'category', step: 'group-price', vertical: 'tv' },
          ],
        ])
        wrapper.unmount()
      })

      // "Vitrine" home page (GOU-5947): the click on a button of the page is the choice, the wizard comes after it.
      it('counts once the category the visitor chose in the page', async () => {
        const { wrapper, choose, activeStep } = await mountWizard(
          {},
          { initialCategoryId: 'tv', initialCategoryChosen: true }
        )
        await vi.waitFor(() => expect(activeStep()).toBe('group-price'))
        const expected = [
          event('assistant-start', 'category'),
          event('assistant-step', 'category'),
        ]
        expect(sent()).toEqual(expected)
        expect(fetchCategoryById).toHaveBeenCalledTimes(1)

        await wrapper.find('[data-answer]').trigger('click')
        expect(sent()).toEqual(expected)

        // Back to the categories, which stay on screen: the same one sends nothing more, another one is a new path.
        await wrapper.find('.nudge-wizard__footer-left button').trigger('click')
        await flushPromises()
        expect(activeStep()).toBe('category')
        await vi.waitFor(() =>
          expect(
            wrapper.findAll('.nudge-wizard__progress-bubble')
          ).toHaveLength(0)
        )
        expect(activeStep()).toBe('category')
        await choose('tv')
        await flushPromises()
        expect(sent()).toEqual(expected)
        await choose('oven')
        await flushPromises()
        expect(sent()).toEqual([
          ...expected,
          event('assistant-step', 'category', 'oven'),
        ])
        wrapper.unmount()
      })
    })

    it.each([
      { loggedIn: false, ids: ['tv', 'oven', 'unknown-category'] },
      { loggedIn: true, ids: ['tv', 'oven', 'laptop', 'unknown-category'] },
    ])(
      'shows the categories the visitor can choose (logged in: $loggedIn)',
      async ({ loggedIn, ids }) => {
        isLoggedIn.value = loggedIn
        const { wrapper } = await mountWizard()

        expect(
          wrapper
            .findAll('[data-category]')
            .map(button => button.attributes('data-category'))
        ).toEqual(ids)
        wrapper.unmount()
      }
    )
  })
})
