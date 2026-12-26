import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { buildVerticalLinks, useVerticalsLinks } from './useVerticalsLinks'

const requests = vi.fn()
registerEndpoint('/api/categories', () => {
  requests()
  return verticalsResponse
})
const verticalsResponse = [
  {
    id: 'refrigerator',
    verticalHomeUrl: 'frigos',
    verticalHomeTitle: 'Réfrigérateurs',
    order: 8,
    popularAttributes: [{ key: 'heavy' }],
    subCategories: [
      {
        id: 'fridge-100-150',
        slug: 'refrigerateur-100-150-litres',
        h1Title: 'Réfrigérateurs de 100 à 150 litres',
        description: 'heavy',
      },
    ],
    guides: ['quel-volume-de-frigo-selon-le-nombre-de-personnes'],
    guideTitles: {
      'quel-volume-de-frigo-selon-le-nombre-de-personnes':
        'Quel volume de frigo choisir selon le nombre de personnes ?',
    },
  },
]

describe('buildVerticalLinks', () => {
  it('keeps enabled verticals, ordered, with sub-category and guide links', () => {
    const links = buildVerticalLinks([
      { id: 'b', verticalHomeUrl: '/b', verticalHomeTitle: 'B', order: 2 },
      {
        id: 'a',
        verticalHomeUrl: '/televiseurs/',
        verticalHomeTitle: 'Téléviseurs',
        order: 1,
        subCategories: [{ id: 's', slug: 'oled', h1Title: 'OLED' }],
        guides: ['guide-tv'],
      },
      { id: 'off', verticalHomeUrl: '/off', enabled: false },
      { id: 'nourl' },
    ])

    expect(links.map(link => link.href)).toEqual(['/televiseurs/', '/b'])
    expect(links[0]?.subCategories).toEqual([
      { id: 'oled', title: 'OLED', href: '/televiseurs/oled' },
    ])
    expect(links[0]?.guides).toEqual([
      { slug: 'guide-tv', href: '/televiseurs/guide-tv' },
    ])
  })

  it('accepts the slug sent by front-api without its leading slash', () => {
    const links = buildVerticalLinks([
      { id: 'tv', verticalHomeUrl: 'televiseurs', verticalHomeTitle: 'TV' },
      { id: 'ext', verticalHomeUrl: 'https://example.org/tv' },
      { id: 'proto', verticalHomeUrl: '//example.org/tv' },
    ])

    expect(links.map(link => link.href)).toEqual(['/televiseurs'])
  })

  it('carries the title of each guide and the icon of the vertical (GOU-4729)', () => {
    const vertical = {
      id: 'tv',
      verticalHomeUrl: 'televiseurs',
      mdiIcon: 'mdi-television',
      guides: ['guide-hdmi', 'guide-blank', 'guide-untitled'],
      guideTitles: {
        'guide-hdmi': 'Combien de ports HDMI faut-il sur une TV ?',
        'guide-blank': ' ',
      },
    }
    const expected = [
      {
        slug: 'guide-hdmi',
        title: 'Combien de ports HDMI faut-il sur une TV ?',
        href: '/televiseurs/guide-hdmi',
      },
      { slug: 'guide-blank', href: '/televiseurs/guide-blank' },
      { slug: 'guide-untitled', href: '/televiseurs/guide-untitled' },
    ]

    const [fromVertical] = buildVerticalLinks([vertical])
    expect(fromVertical?.icon).toBe('mdi-television')
    expect(fromVertical?.guides).toEqual(expected)

    // The list state has no guides: they come from the extras, as `[slug, title?]`.
    const { guides: _guides, guideTitles: _titles, ...listEntry } = vertical
    const [fromExtras] = buildVerticalLinks(
      [listEntry],
      [
        {
          id: 'tv',
          guides: [
            ['guide-hdmi', 'Combien de ports HDMI faut-il sur une TV ?'],
            ['guide-blank', ' '],
            ['guide-untitled'],
          ],
        },
      ]
    )
    expect(fromExtras?.guides).toEqual(expected)
  })
})

// GOU-4454: the list state drops sub-categories and guides (GOU-2801); the links must not.
describe('useVerticalsLinks', () => {
  const Probe = defineComponent({
    async setup() {
      const links = await useVerticalsLinks()
      return () => h('pre', JSON.stringify(links.value))
    },
  })

  it('sends no request when the footer already holds the links (GOU-5359)', async () => {
    const footer = await mountSuspended(Probe)
    const sentForFooter = requests.mock.calls.length
    expect(footer.text()).toContain('Quel volume de frigo')

    // Past the lifetime of the module caches: only the loaded key can avoid the request.
    const later = Date.now() + 24 * 60 * 60 * 1000
    const clock = vi.spyOn(Date, 'now').mockReturnValue(later)
    try {
      const page = await mountSuspended(Probe)
      expect(page.text()).toBe(footer.text())
      expect(requests).toHaveBeenCalledTimes(sentForFooter)
    } finally {
      clock.mockRestore()
    }
  })

  it('links the sub-categories and guides sent by the API', async () => {
    const wrapper = await mountSuspended(Probe)
    const links = JSON.parse(wrapper.text())

    expect(links).toEqual([
      {
        id: 'refrigerator',
        title: 'Réfrigérateurs',
        href: '/frigos',
        subCategories: [
          {
            id: 'refrigerateur-100-150-litres',
            title: 'Réfrigérateurs de 100 à 150 litres',
            href: '/frigos/refrigerateur-100-150-litres',
          },
        ],
        guides: [
          {
            slug: 'quel-volume-de-frigo-selon-le-nombre-de-personnes',
            title:
              'Quel volume de frigo choisir selon le nombre de personnes ?',
            href: '/frigos/quel-volume-de-frigo-selon-le-nombre-de-personnes',
          },
        ],
      },
    ])
  })
})
