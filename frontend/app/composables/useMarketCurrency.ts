import {
  getEditionCurrency,
  getEditionFromHostname,
  type EditionCurrency,
} from '~~/shared/utils/editions'

/** Currency of the market of the site, for a price that front-api returns without one (ADR 0025). */
export const useMarketCurrency = (): EditionCurrency =>
  getEditionCurrency(getEditionFromHostname(useRequestURL().hostname).edition)
