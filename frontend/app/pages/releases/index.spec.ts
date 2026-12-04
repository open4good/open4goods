import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'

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

registerEndpoint('/api/releases', () => [release])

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

const mountPage = () =>
  mountSuspended(ReleasesPage, {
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

describe('releases page', () => {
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
})
