import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import HomeVitrineFigures from './HomeVitrineFigures.vue'

/** Invented counts. */
const COUNTS = {
  partnersCount: 321,
  productsCount: 6543,
  impactScoreProductsCount: 9876,
  impactScoreCategoriesCount: 7,
  openDataMillions: 210,
}

const readPanels = async (
  counts: Partial<Record<keyof typeof COUNTS, number>>,
  edition: 'fr-FR' | 'fr-BE' | 'de-AT' = 'fr-FR'
) => {
  const { $i18n } = useNuxtApp()
  await $i18n.loadLocaleMessages(edition)
  $i18n.locale.value = edition
  const section = await mountSuspended(HomeVitrineFigures, { props: counts })
  const clean = (text: string) => text.replace(/\s+/g, ' ')
  const result = {
    headings: section
      .findAll('h2, h3')
      .map(heading => `${heading.element.tagName} ${clean(heading.text())}`),
    texts: section.findAll('p').map(text => clean(text.text())),
    links: section.findAll('a').map(link => link.attributes('href')),
  }
  section.unmount()
  return result
}

describe('HomeVitrineFigures', () => {
  it('shows the counts of the French market, under a section title', async () => {
    const { headings, texts, links } = await readPanels(COUNTS)

    expect(headings).toEqual([
      'H2 Nos engagements',
      'H3 9 876 produits notés sur 20',
      'H3 321 marchands partenaires',
      'H3 210 M de produits en données ouvertes',
    ])
    expect(texts[0]).toMatch(
      /Note environnementale publiée pour 7 catégories\.$/
    )
    expect(texts[1]).toMatch(/neuf et occasion, pour 6 543 produits\.$/)
    expect(texts[2]).toBe(
      "Le code de Nudger est open source. Classement sans lien avec l'affiliation. Comparateur indépendant, hébergé en Europe, fait en France. Sans compte à créer. Aucune donnée personnelle revendue."
    )
    expect(links).toEqual([
      '/impact-score',
      expect.stringContaining('categories'),
      expect.stringContaining('partenaires'),
      '/opendata',
      '/opensource',
    ])
  })

  it.each([
    ['absent', {}],
    ['at zero', Object.fromEntries(Object.keys(COUNTS).map(key => [key, 0]))],
  ])('opens on words when the counts are %s', async (_, counts) => {
    const { headings, texts } = await readPanels(counts)

    expect(headings.slice(1)).toEqual([
      'H3 ImpactScore : une note sur 20',
      "H3 Prix : l'historique du neuf et de l'occasion",
      'H3 Ouvert : code et données publics',
    ])
    expect(texts[0]).toMatch(/publiée pour chaque catégorie notée\.$/)
    expect(texts[1]).toBe(
      "Comparez les prix des marchands partenaires. Repérez le bon moment pour acheter avec l'historique du meilleur prix, neuf et occasion."
    )
    expect(texts.join(' ')).not.toMatch(/\d/)
  })

  it('takes each count on its own', async () => {
    const { headings, texts } = await readPanels({
      ...COUNTS,
      partnersCount: 0,
      impactScoreCategoriesCount: undefined,
    })

    expect(headings[1]).toBe('H3 9 876 produits notés sur 20')
    expect(headings[2]).toBe("H3 Prix : l'historique du neuf et de l'occasion")
    expect(texts[0]).toMatch(/chaque catégorie notée\.$/)
    expect(texts[1]).toMatch(/^Comparez les prix.* pour 6 543 produits\.$/)
  })

  it.each([
    ['fr-BE', 'hébergé en Europe.'],
    ['de-AT', 'in Frankreich entwickelt'],
  ] as const)('has no count in %s', async (edition, origin) => {
    const { headings, texts } = await readPanels(COUNTS, edition)

    expect(headings).toHaveLength(4)
    expect(
      [...headings.map(text => text.slice(3)), ...texts].join(' ')
    ).not.toMatch(/\d{3}|\b7\b/)
    expect(texts[2]).toContain(origin)
    expect(texts[2]).not.toContain('home.')
  })
})
