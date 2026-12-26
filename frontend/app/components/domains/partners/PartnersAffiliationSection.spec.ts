import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import PartnersAffiliationSection from './PartnersAffiliationSection.vue'

vi.mock('vuetify', async importOriginal => ({
  ...(await importOriginal<typeof import('vuetify')>()),
  useDisplay: () => ({
    xlAndUp: { value: false },
    lgAndUp: { value: false },
    mdAndUp: { value: true },
    smAndUp: { value: true },
  }),
}))

describe('PartnersAffiliationSection', () => {
  const baseProps = {
    title: 'Nos partenaires',
    subtitle: 'Ils nous font confiance',
    searchLabel: 'Rechercher',
    searchPlaceholder: 'Nom du partenaire',
    emptyStateLabel: 'Aucun résultat',
    noPartnersLabel: 'Pas encore de marchand',
    carouselAriaLabel: 'Carrousel',
    linkLabel: 'Visiter',
    partners: [
      {
        id: 'alpha',
        name: 'Alpha Market',
        affiliationLink: 'https://alpha.example',
        logoUrl: 'https://cdn.example/alpha.png',
      },
      {
        id: 'beta',
        name: 'Beta Shop',
        affiliationLink: 'https://beta.example',
        logoUrl: 'https://cdn.example/beta.png',
      },
    ],
  }

  beforeEach(() => {
    vi.clearAllMocks()
  })

  const mountComponent = async (props = {}) =>
    await mountSuspended(PartnersAffiliationSection, {
      props: {
        ...baseProps,
        ...props,
      },
    })

  it('renders a searchable carousel of partners', async () => {
    const wrapper = await mountComponent()

    const input = wrapper.find('input[type="text"]')
    expect(input.exists()).toBe(true)

    const cards = wrapper.findAll('.partners-affiliation__card')
    expect(cards.length).toBeGreaterThan(0)

    await wrapper.unmount()
  })

  it('filters partners when the search term changes', async () => {
    const wrapper = await mountComponent()

    const input = wrapper.find('input[type="text"]')
    await input.setValue('Beta')

    await wrapper.vm.$nextTick()

    const visibleNames = wrapper
      .findAll('.partners-affiliation__card h3')
      .map(card => card.text())

    expect(visibleNames).toEqual(['Beta Shop'])

    await wrapper.unmount()
  })

  it('shows an empty state when no partners match', async () => {
    const wrapper = await mountComponent()

    const input = wrapper.find('input[type="text"]')
    await input.setValue('Nonexistent')

    await wrapper.vm.$nextTick()

    const alert = wrapper.find('.v-alert')
    expect(alert.exists()).toBe(true)
    expect(alert.text()).toBe(baseProps.emptyStateLabel)
    expect(wrapper.text()).toContain(baseProps.subtitle)

    await wrapper.unmount()
  })

  it('replaces the subtitle, the search and the list by a sentence without partners (GOU-5367)', async () => {
    const wrapper = await mountComponent({ partners: [] })

    expect(wrapper.get('.v-alert').text()).toBe(baseProps.noPartnersLabel)
    expect(wrapper.get('h2').text()).toBe(baseProps.title)
    expect(wrapper.text()).not.toContain(baseProps.subtitle)
    expect(wrapper.text()).not.toContain(baseProps.emptyStateLabel)
    expect(wrapper.find('input').exists()).toBe(false)
    expect(wrapper.find('.v-carousel').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('renders every partner across all carousel slides, not just the active one', async () => {
    // Regression guard: SEO crawlers (and curl without JS) only ever receive the
    // server-rendered HTML. v-carousel-item lazily mounts its content, so without
    // `eager`, only the active slide's partners end up in the markup even though
    // the full list is available server-side.
    const manyPartners = Array.from({ length: 10 }, (_, index) => ({
      id: `partner-${index}`,
      name: `Partner ${index}`,
      affiliationLink: `https://partner-${index}.example`,
      logoUrl: `https://cdn.example/partner-${index}.png`,
    }))

    const wrapper = await mountComponent({ partners: manyPartners })

    const cards = wrapper.findAll('.partners-affiliation__card')
    expect(cards.length).toBe(manyPartners.length)

    await wrapper.unmount()
  })

  it('lets a domain name wrap before its extension, text unchanged (GOU-5281)', async () => {
    const wrapper = await mountComponent({
      partners: [
        { id: 'domain', name: 'natureetdecouvertes.com' },
        { id: 'plain', name: 'Carrefour - marketplace' },
      ],
    })

    const [domain, plain] = wrapper.findAll('.partners-affiliation__card h3')
    expect(domain!.element.textContent!.trim()).toBe('natureetdecouvertes.com')
    expect(domain!.findAll('wbr')).toHaveLength(1)
    expect(plain!.element.textContent!.trim()).toBe('Carrefour - marketplace')
    expect(plain!.find('wbr').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('links to the affiliation path, else the portal, else nothing (GOU-5265)', async () => {
    const wrapper = await mountComponent({
      partners: [
        {
          id: 'affiliated',
          name: 'Affiliated',
          affiliationLink: '/contrib/token',
          portalUrl: 'https://affiliated.example',
        },
        {
          id: 'portal',
          name: 'Portal',
          portalUrl: 'https://portal.example',
        },
        { id: 'unlinked', name: 'Unlinked' },
      ],
    })

    const [affiliated, portal, unlinked] = wrapper.findAll(
      '.partners-affiliation__card'
    )

    for (const [card, href, name] of [
      [affiliated!, '/contrib/token', 'Affiliated'],
      [portal!, 'https://portal.example', 'Portal'],
    ] as const) {
      const link = card.get('a')
      expect(link.attributes('href')).toBe(href)
      expect(link.attributes('target')).toBe('_blank')
      expect(link.attributes('rel')).toBe('noopener nofollow')
      expect(link.attributes('aria-label')).toBe(`Visiter – ${name}`)
      expect(card.text()).toContain(baseProps.linkLabel)
    }

    expect(unlinked!.text()).toContain('Unlinked')
    expect(unlinked!.find('a').exists()).toBe(false)
    expect(
      unlinked!
        .get('.partners-affiliation__card-surface')
        .attributes('aria-label')
    ).toBeUndefined()
    expect(unlinked!.text()).not.toContain(baseProps.linkLabel)

    await wrapper.unmount()
  })
})
