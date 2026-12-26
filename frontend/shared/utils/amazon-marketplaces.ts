import type { Edition } from './editions'

/** Amazon store of each market, named as front-api records it. Kept out of `editions.ts`, which every page loads. */
export const AMAZON_MARKETPLACES: Record<Edition, string> = {
  'fr-FR': 'amazon.fr',
  'de-AT': 'amazon.de',
  'fr-BE': 'amazon.com.be',
}
