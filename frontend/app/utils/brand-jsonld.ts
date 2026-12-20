export interface BrandJsonLdInput {
  name: string
  url?: string | null
}

/**
 * JSON-LD of the brand page (GOU-4662): only what the page shows, the brand
 * name and its canonical URL. Deliberately never emits `Rating` /
 * `AggregateRating`: the Impact Score is a computed indicator, not a customer
 * review.
 */
export const buildBrandJsonLd = (
  input: BrandJsonLdInput
): Record<string, unknown> => ({
  '@context': 'https://schema.org',
  '@type': 'Brand',
  name: input.name,
  ...(input.url ? { url: input.url } : {}),
})
