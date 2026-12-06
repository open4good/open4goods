export interface BrandSourceDate {
  /** `YYYY-MM-DD`, for the `datetime` attribute of `<time>`. */
  iso: string
  label: string
}

/**
 * Date of a brand commitment or recall (GOU-3733). `$fetch` hands it over as an ISO
 * string; UTC keeps the server and the client labels equal. Null when missing or invalid.
 */
export const toBrandSourceDate = (
  value: Date | string | null | undefined,
  locale: string
): BrandSourceDate | null => {
  if (!value) {
    return null
  }
  const date = value instanceof Date ? value : new Date(value)
  if (Number.isNaN(date.getTime())) {
    return null
  }
  return {
    iso: date.toISOString().slice(0, 10),
    label: new Intl.DateTimeFormat(locale, {
      dateStyle: 'long',
      timeZone: 'UTC',
    }).format(date),
  }
}
