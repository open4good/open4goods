import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import CategoryImpactBrandPart from './CategoryImpactBrandPart.vue'

// "Part marque" section of the category methodology page (GOU-4409, study
// GOU-3874 § 7), rendered with the fr-FR messages of the app.
describe('CategoryImpactBrandPart', () => {
  it('gives the source, edition, weight and every rule of the brand part', async () => {
    const wrapper = await mountSuspended(CategoryImpactBrandPart, {
      props: {
        categoryLabel: 'téléviseurs',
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
    })

    const text = wrapper.text().replace(/\s/g, ' ')
    expect(text).toContain(
      "Un critère de l'ImpactScore des téléviseurs vient de la marque et non du produit"
    )
    expect(
      wrapper.get('[data-test="category-brand-part-edition"]').text()
    ).toContain('Source : Baromètre SAV Fnac Darty, édition 2026.')
    expect(wrapper.get('time').attributes('datetime')).toBe('2026-10-08')
    const link = wrapper.get('[data-test="category-brand-part-link"]')
    expect(link.attributes('href')).toBe('https://www.darty.com/barometre-sav')
    expect(link.attributes('rel')).toContain('noopener')
    expect(
      wrapper
        .get('[data-test="category-brand-part-weight"]')
        .text()
        .replace(/\s/g, ' ')
    ).toContain('Poids : 5 %')
    for (const rule of [
      'fiabilité sur 2 ans',
      'ramenée sur 20',
      'Proline',
      'sous le seuil',
      'vendus et réparés par Fnac Darty',
      'ne compte pas dans la couverture',
    ]) {
      expect(text).toContain(rule)
    }
  })

  it('says no product has a brand value when no edition covers the category', async () => {
    const wrapper = await mountSuspended(CategoryImpactBrandPart, {
      props: {
        categoryLabel: 'climatiseurs',
        brandCriteria: [
          {
            criterion: 'BRAND_RELIABILITY',
            source: 'FNAC_DARTY_SERVICE_BAROMETER',
            edition: null,
            publishedAt: null,
            url: null,
            weight: 0.05,
          },
        ],
      },
    })

    expect(
      wrapper.get('[data-test="category-brand-part-no-edition"]').text()
    ).toBe(
      "Aucune édition en vigueur du Baromètre SAV Fnac Darty ne couvre les climatiseurs : aucun produit n'a encore de valeur de marque."
    )
    expect(
      wrapper.find('[data-test="category-brand-part-link"]').exists()
    ).toBe(false)
  })
})
