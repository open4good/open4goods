// Cut-out products of the "Vitrine" home page (GOU-5944), by vertical id: pixel size of each file of
// `public/homepage/vitrine/`. Made and measured by `docs/design/maquettes/accueil/outils/visuels.mjs`.
const VISUALS = {
  tv: { tile: [225, 196], medium: [480, 419], large: [840, 733] },
  oven: { tile: [208, 196], medium: [480, 452], large: [840, 791] },
  smartphones: { tile: [151, 196], medium: [370, 480], large: [648, 840] },
  dishwasher: { tile: [188, 196], medium: [461, 480], large: [807, 840] },
  'washing-machine': {
    tile: [179, 196],
    medium: [438, 480],
    large: [766, 840],
  },
  refrigerator: { tile: [101, 196], medium: [246, 480], large: [431, 840] },
  'wine-cooler': { tile: [147, 196], medium: [359, 480], large: [629, 840] },
  'air-conditioner': {
    tile: [272, 123],
    medium: [480, 218],
    large: [840, 381],
  },
  freezer: { tile: [78, 196], medium: [191, 480], large: [334, 840] },
  // Not a category: the real washing machine of the product section (GTIN 8447562034692).
  'example-washing-machine': {
    tile: [151, 196],
    medium: [370, 480],
    large: [647, 840],
  },
} as const satisfies Record<
  string,
  Record<HomeVitrineVisualSize, readonly [width: number, height: number]>
>

/** `tile`: 98 px high in a category tile; `medium` and `large`: the two widths of a `srcset`. All for 2x screens. */
export type HomeVitrineVisualSize = 'tile' | 'medium' | 'large'
export type HomeVitrineVisualId = keyof typeof VISUALS

export interface HomeVitrineImage {
  src: string
  width: number
  height: number
}

export const hasHomeVitrineVisual = (
  id: string | null | undefined
): id is HomeVitrineVisualId => Boolean(id) && Object.hasOwn(VISUALS, id!)

export const homeVitrineImage = (
  id: HomeVitrineVisualId,
  size: HomeVitrineVisualSize
): HomeVitrineImage => {
  const [width, height] = VISUALS[id][size]
  return { src: `/homepage/vitrine/${id}-${size}.webp`, width, height }
}

/** Attributes of a product shown larger than a tile: bind them on `<img>` with its own `sizes`. */
export const homeVitrineObject = (id: HomeVitrineVisualId) => {
  const medium = homeVitrineImage(id, 'medium')
  const large = homeVitrineImage(id, 'large')
  return {
    ...medium,
    srcset: `${medium.src} ${medium.width}w, ${large.src} ${large.width}w`,
  }
}
