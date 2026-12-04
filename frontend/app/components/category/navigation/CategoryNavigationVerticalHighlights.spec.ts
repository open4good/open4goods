import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import CategoryNavigationVerticalHighlights from './CategoryNavigationVerticalHighlights.vue'
import type { GoogleCategoryDto } from '~~/shared/api-client'
import type { DocsDoc } from '~/composables/useDocsContent'

const verticals = [
  {
    googleCategoryId: 1,
    title: 'Téléviseurs',
    vertical: {
      id: 'tv',
      verticalHomeUrl: 'televiseurs',
      verticalHomeTitle: 'Téléviseurs',
      subCategories: [
        { id: 'tv-32', slug: 'televiseur-32-pouces', title: 'TV 32 pouces' },
      ],
    },
  },
  {
    googleCategoryId: 2,
    title: 'Fours',
    vertical: {
      id: 'oven',
      verticalHomeUrl: 'fours',
      verticalHomeTitle: 'Fours',
    },
  },
] as unknown as GoogleCategoryDto[]

const guidesMap = new Map<string, DocsDoc[]>([
  [
    'tv',
    [
      {
        path: '/guides/oled-qled-ou-led',
        title: 'OLED, QLED ou LED',
      } as DocsDoc,
    ],
  ],
])

describe('CategoryNavigationVerticalHighlights', () => {
  // GOU-3580: the card was a link around the chip links; the HTML parser splits
  // nested anchors, which rendered empty duplicate links around each title.
  it('renders one titled link per vertical and never nests links', async () => {
    const wrapper = await mountSuspended(CategoryNavigationVerticalHighlights, {
      props: { verticals, guidesMap },
    })

    expect(wrapper.findAll('a a')).toHaveLength(0)

    for (const [href, title] of [
      ['/televiseurs', 'Téléviseurs'],
      ['/fours', 'Fours'],
    ]) {
      const links = wrapper
        .findAll('a')
        .filter(link => link.attributes('href') === href)
      expect(links).toHaveLength(1)
      expect(links[0]!.text()).toBe(title)
      expect(links[0]!.element.closest('h3')).not.toBeNull()
    }

    for (const link of wrapper.findAll('a')) {
      expect(link.text().trim()).not.toBe('')
    }
  })
})
