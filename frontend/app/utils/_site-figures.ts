import type { CategoriesStatsDto } from '~~/shared/api-client'

/** Figures of the site shown on the home page and on the press page, from `/api/stats/categories`. */
export interface SiteFigures {
  /** Merchants compared. */
  partnersCount?: number
  /** Products with an ImpactScore and an offer. */
  ratedProductsCount?: number
  /** Categories with at least one of them. */
  ratedCategoriesCount?: number
  /** Rows of the published GTIN and ISBN files, in millions. */
  openDataMillions?: number
}

const toCount = (value: number | null | undefined): number | undefined =>
  typeof value === 'number' && Number.isFinite(value) && value >= 0
    ? value
    : undefined

/** One reading of the statistics, so that two pages never show two figures. A missing count stays `undefined`. */
export const resolveSiteFigures = (
  stats: CategoriesStatsDto | null | undefined
): SiteFigures => {
  const gtinCount = toCount(stats?.gtinOpenDataItemsCount)
  const isbnCount = toCount(stats?.isbnOpenDataItemsCount)
  // Counts come from the published manifest: a missing one hides the figure.
  const openDataMillions =
    gtinCount === undefined || isbnCount === undefined
      ? 0
      : Math.round((gtinCount + isbnCount) / 1_000_000)

  return {
    partnersCount: toCount(stats?.affiliationPartnersCount),
    ratedProductsCount: toCount(stats?.impactScoreProductsCount),
    ratedCategoriesCount: stats?.detailedStats
      ? Object.values(stats.detailedStats).filter(
          ({ ratedProducts }) => (ratedProducts ?? 0) > 0
        ).length
      : undefined,
    openDataMillions: openDataMillions > 0 ? openDataMillions : undefined,
  }
}
