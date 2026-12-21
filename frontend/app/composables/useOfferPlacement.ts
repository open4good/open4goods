import type { InjectionKey } from 'vue'
import { inject, provide } from 'vue'

/**
 * `placement` of the merchant clicks (`product-redirect`, `affiliate-click`) of the offer lines of
 * a block, when the page has several blocks of cards: `top-rated-inset` (GOU-4642). None: the
 * offer lines send their own (`price-row`, `price-row-alternative`).
 */
const offerPlacementKey: InjectionKey<string> = Symbol('offer-placement')

export const provideOfferPlacement = (placement: string) => {
  provide(offerPlacementKey, placement)
}

export const useOfferPlacement = () => inject(offerPlacementKey, null)
