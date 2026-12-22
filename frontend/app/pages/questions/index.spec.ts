import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import QuestionsPage from './index.vue'
import { renderedHeadTags } from '~/tests/head-tags'

describe('/questions page', () => {
  it('renders one h1 before any h2', async () => {
    useRuntimeConfig().public.questionsEnabled = true
    registerEndpoint('/api/questions/pages', () => ({
      data: [],
      page: { totalPages: 1 },
    }))
    const wrapper = await mountSuspended(QuestionsPage)
    const headings = wrapper
      .findAll('h1, h2')
      .map(heading => heading.element.tagName)
    expect(headings.filter(tag => tag === 'H1')).toHaveLength(1)
    expect(headings[0]).toBe('H1')
    const tags = await renderedHeadTags()
    const title = tags.find(tag => tag.tag === 'title')
    expect(title?.textContent).toBe(
      useNuxtApp().$i18n.t('questions.hub.metaTitle')
    )
  })
})
