/**
 * Slug of a category: lowercase words of any alphabet, joined by hyphens. The slugs of an edition are written in its
 * language (ADR 0025, D16): `lave-linge`, `kühlschränke`. To test on a decoded segment, not on a raw URL.
 */
export const CATEGORY_SLUG_PATTERN = /^\p{Ll}+(?:-\p{Ll}+)*$/u

/** Percent-decodes a path or a segment; a malformed one is returned as is, so that no pattern accepts it. */
export const decodePath = (path: string): string => {
  try {
    return decodeURIComponent(path)
  } catch {
    return path
  }
}
