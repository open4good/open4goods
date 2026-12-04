import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'

import type { ReleaseNote } from '~~/types/releases'

import ReleasesPage from './index.vue'

const release: ReleaseNote = {
  name: 'v1.2.0',
  slug: 'v1-2-0',
  contentHtml: '<p>Notes</p>',
  publishedAt: '2026-12-01',
  summary: null,
  sections: [],
}

const nextRelease: ReleaseNote = {
  ...release,
  name: 'v1.3.0',
  slug: 'v1-3-0',
}

let servedReleases: ReleaseNote[] = [release]
registerEndpoint('/api/releases', () => servedReleases)

const ReleaseAccordionStub = defineComponent({
  name: 'ReleaseAccordion',
  props: {
    releases: { type: Array, default: () => [] },
    loading: { type: Boolean, default: false },
    error: { type: Object, default: null },
  },
  emits: ['retry'],
  setup: () => () => h('div', { class: 'release-accordion-stub' }),
})

type PageWrapper = Awaited<ReturnType<typeof mountSuspended>>

// Each test unmounts its pages, as a navigation would: the cached notes are
// purged once no page uses them any more.
const mounted: PageWrapper[] = []

const mountPage = async () => {
  const wrapper = await mountSuspended(ReleasesPage, {
    global: {
      stubs: {
        LatestReleaseBadge: true,
        ReleaseAccordion: ReleaseAccordionStub,
        HeroEducationCard: defineComponent({
          name: 'HeroEducationCard',
          setup: () => () => h('div', { class: 'hero-education-card-stub' }),
        }),
      },
    },
  })
  mounted.push(wrapper)
  return wrapper
}

describe('releases page', () => {
  afterEach(async () => {
    mounted.splice(0).forEach(wrapper => wrapper.unmount())
    await nextTick()
    servedReleases = [release]
  })

  it('shows the education card in the header media column', async () => {
    const wrapper = await mountPage()

    expect(wrapper.find('.page-header__media').exists()).toBe(true)
    expect(wrapper.find('.hero-education-card-stub').exists()).toBe(true)
  })

  it('keeps the retry handler when the notes come from the cache', async () => {
    await mountPage()
    const wrapper = await mountPage()

    const accordion = wrapper.findComponent(ReleaseAccordionStub)
    expect(accordion.props('releases')).toEqual([release])
    expect(accordion.vm.$.vnode.props?.onRetry).toBeTypeOf('function')
  })

  it('shows the notes again when the page is mounted a second time', async () => {
    const first = await mountPage()
    mounted.splice(mounted.indexOf(first), 1)
    first.unmount()
    await nextTick()

    const wrapper = await mountPage()

    await expect
      .poll(() =>
        wrapper.findComponent(ReleaseAccordionStub).props('releases')
      )
      .toEqual([release])
  })

  it('refetches the notes on retry, even after a first success', async () => {
    const wrapper = await mountPage()
    const accordion = wrapper.findComponent(ReleaseAccordionStub)
    await expect.poll(() => accordion.props('releases')).toEqual([release])

    servedReleases = [nextRelease]
    accordion.vm.$emit('retry')

    await expect
      .poll(() => wrapper.findComponent(ReleaseAccordionStub).props('releases'))
      .toEqual([nextRelease])
  })
})
