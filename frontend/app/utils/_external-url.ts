/**
 * Trimmed URL when it is absolute in `http:` or `https:`, null otherwise (GOU-3733).
 * Links of third-party feeds (RappelConso, Safety Gate, commitments) are rendered in
 * `href`: a `javascript:` or `data:` URL would run in the page, so it shows nothing.
 */
export const toExternalHttpUrl = (
  value: string | null | undefined
): string | null => {
  const url = value?.trim()
  if (!url) {
    return null
  }
  try {
    const { protocol } = new URL(url)
    return protocol === 'http:' || protocol === 'https:' ? url : null
  } catch {
    return null
  }
}
