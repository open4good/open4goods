/* eslint-disable no-restricted-syntax -- colours of the products sold, not of the design: no theme role holds them */

/**
 * Tint of each `COLOR` code (values of `verticals/.../attributes/COLOR.yml`), as CSS backgrounds. Colours of products,
 * not of the site: they do not follow the theme.
 */
export const PRODUCT_COLOR_TINTS: Readonly<Record<string, string>> = {
  BLACK: '#2b2e33',
  WHITE: '#ffffff',
  GREY: '#8b9096',
  SILVER: '#d3d6da',
  BLUE: '#3f6fb5',
  GREEN: '#6fa287',
  RED: '#c0322f',
  PINK: '#efb6c4',
  PURPLE: '#9a86c4',
  YELLOW: '#f2d35b',
  ORANGE: '#e8803a',
  GOLD: '#d9b77e',
  BEIGE: '#e6dac8',
  BROWN: '#7a5540',
  MULTICOLOR:
    'conic-gradient(#c0322f, #f2d35b, #6fa287, #3f6fb5, #9a86c4, #c0322f)',
  TRANSPARENT:
    'repeating-conic-gradient(#d3d6da 0% 25%, #ffffff 0% 50%) 50% / 50% 50%',
}

/**
 * Tint of the shades (`variants.shades` of `smartphones.yml`) that must not look like another one of their colour. A shade
 * without a tint here takes the one of its `COLOR` code.
 */
export const PRODUCT_SHADE_TINTS: Readonly<Record<string, string>> = {
  'bleu nuit': '#26356b',
  'bleu marine': '#26356b',
  navy: '#26356b',
  'bleu océan': '#2a5c8f',
  'bleu clair': '#bcd3ee',
  'bleu ciel': '#bcd3ee',
  'bleu glacier': '#d3e3ee',
  'vert menthe': '#cfe9d9',
  menthe: '#cfe9d9',
  'vert sauge': '#a9b8a0',
  'vert olive': '#6b7043',
  'rose poudré': '#f3dcd9',
  'titane naturel': '#b5aca0',
  'gris sidéral': '#55585e',
  'noir graphite': '#4b4e54',
  graphite: '#4b4e54',
  'lumière stellaire': '#f3ede0',
  lavande: '#d2c9ea',
  'titane désert': '#c9ae93',
}

const tintOf = (
  tints: Readonly<Record<string, string>>,
  key: string | undefined
): string | null => (key && Object.hasOwn(tints, key) ? tints[key]! : null)

/**
 * @param color `COLOR` code
 * @param shade French shade of the titles, when known
 * @returns the CSS background of the shade, else of the colour; `null` for an unknown or missing colour
 */
export const resolveProductColorTint = (
  color: string | null | undefined,
  shade?: string | null
): string | null =>
  tintOf(PRODUCT_SHADE_TINTS, shade?.trim().toLowerCase()) ??
  tintOf(PRODUCT_COLOR_TINTS, color?.trim().toUpperCase())
