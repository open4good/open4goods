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

/** @returns the CSS background of a `COLOR` code, `null` for an unknown or missing colour */
export const resolveProductColorTint = (
  color: string | null | undefined
): string | null => {
  const code = color?.trim().toUpperCase()
  return code && Object.hasOwn(PRODUCT_COLOR_TINTS, code)
    ? PRODUCT_COLOR_TINTS[code]!
    : null
}
