/** Cut-out image of a featured product, served from `app/public`. */
export interface HomeFeaturedProductImage {
  src: string
  width: number
  height: number
}

/** Product shown by the home page, limited to the fields it displays. An unknown value has no key. */
export interface HomeFeaturedProduct {
  name: string
  /** Vertical id, for the category words of the texts. */
  verticalId: string
  /** Path of the product page. */
  path: string
  image: HomeFeaturedProductImage
  /** Date of the values shown (epoch ms): of the price with an offer, else of the product. */
  checkedAt?: number
  /** Out of 20, one decimal, as on the product page. */
  score: number
  /** Rank level of the product page, for the colour and the word of the note. */
  level?: 'excellent' | 'good' | 'fair' | 'poor'
  betterThanPercent?: number
  /** Only for a first place, tied when `betterThanPercent` is under 100: the product page words the other ranks by percent. */
  firstOf?: number
  energyClass?: string
  /** Litres per cycle. */
  waterPerCycle?: number
  warrantyYears?: number
  noiseDb?: number
  /** Cheapest new offer, French market only. */
  price?: {
    amount: number
    currency: string
    /** Lowest and highest new prices followed: absent without a history that places the price between two bounds. */
    range?: { lowest: number; highest: number }
  }
}

/** Response of `GET /api/home/featured-product`; `product` is null when no product of the list can be shown. */
export interface HomeFeaturedProductResponse {
  product: HomeFeaturedProduct | null
}
