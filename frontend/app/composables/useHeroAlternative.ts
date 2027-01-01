import { computed, type Ref } from 'vue'
import { useAsyncData, useNuxtApp } from '#app'
import type {
  ProductCardDto,
  ProductCardSearchResponseDto,
  ProductDto,
} from '~~/shared/api-client'
import type { ProductCardsPayload } from '~~/shared/types/product-cards'
import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'
import {
  buildHeroAlternativeReference,
  HERO_ALTERNATIVE_PAGE_SIZE,
  pickHeroAlternative,
  resolveCandidateNewPrice,
  resolveScoreOn20,
} from '~/utils/_hero-alternative'

/** The card of the product hero, with what it gains over the product of the page. */
export interface HeroAlternative {
  product: ProductCardDto
  score: number
  scoreGain: number
  newPrice: number
  saving: number
}

/**
 * Better rated, cheaper, same-use product shown in the hero (rule in
 * `utils/_hero-alternative.ts`).
 *
 * Fetched during SSR, under its own key, so the hero has its final height at
 * first paint (no layout shift) and the link is crawlable. A failed search
 * shows no card: it never blocks the page.
 */
export function useHeroAlternative(
  productRef: Ref<ProductDto | null | undefined>,
  verticalIdRef: Ref<string | null | undefined>
) {
  // CSRF-aware client of this request (plugins/csrf-fetch.ts), captured at setup.
  const { $fetch: csrfFetch } = useNuxtApp()

  const reference = computed(() =>
    buildHeroAlternativeReference(productRef.value, verticalIdRef.value)
  )

  const key = computed(
    () =>
      `hero-alternative:${reference.value?.verticalId ?? ''}:${reference.value?.gtin ?? ''}`
  )

  const { data } = useAsyncData<HeroAlternative | null>(
    key,
    async (_nuxtApp, { signal }: { signal?: AbortSignal }) => {
      const ref = reference.value
      if (!ref) {
        return null
      }
      try {
        const response = await csrfFetch<ProductCardSearchResponseDto>(
          '/api/products/cards',
          {
            method: 'POST',
            signal,
            body: {
              verticalId: ref.verticalId,
              pageSize: HERO_ALTERNATIVE_PAGE_SIZE,
              pageNumber: 0,
              sort: {
                sorts: [{ field: ECOSCORE_RELATIVE_FIELD, order: 'desc' }],
              },
              filters: { filters: ref.filters },
            } satisfies ProductCardsPayload,
          }
        )
        const candidates = Array.isArray(response.products?.data)
          ? response.products.data
          : []
        const picked = pickHeroAlternative(candidates, ref)
        const score = resolveScoreOn20(picked?.scores)
        const newOffer = picked && resolveCandidateNewPrice(picked)
        const newPrice = newOffer?.price
        if (!picked || score == null || typeof newPrice !== 'number') {
          return null
        }
        return {
          // The link opens the page that has the price shown.
          product: {
            ...picked,
            fullSlug: newOffer?.fullSlug ?? picked.fullSlug,
          },
          score,
          scoreGain: Math.round((score - ref.score) * 10) / 10,
          newPrice,
          saving: Math.round((ref.newPrice - newPrice) * 100) / 100,
        }
      } catch (error) {
        console.error('Failed to fetch the hero alternative', {
          error,
          gtin: ref.gtin,
          verticalId: ref.verticalId,
        })
        return null
      }
    },
    { server: true, default: () => null }
  )

  return { alternative: computed(() => data.value ?? null) }
}
