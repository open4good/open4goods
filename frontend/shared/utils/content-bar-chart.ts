/**
 * Rows of a `::bar-chart` written in a blog article or a buying guide (GOU-3264, syntax in
 * docs/markdown-mapping.md). MDC hands the YAML `data` over as an array (`:data` JSON prop); a JSON
 * string is accepted too.
 */
export interface BarChartRow {
  label: string
  value: number
  /** Bar length, 0 to 100 % of the largest value. */
  percent: number
}

const toRow = (item: unknown): Omit<BarChartRow, 'percent'> | null => {
  if (!item || typeof item !== 'object') {
    return null
  }
  const { label, value } = item as { label?: unknown; value?: unknown }
  const text =
    typeof label === 'string' || typeof label === 'number'
      ? String(label).trim()
      : ''
  const number =
    typeof value === 'number'
      ? value
      : typeof value === 'string' && value.trim() !== ''
        ? Number(value)
        : Number.NaN
  return text && Number.isFinite(number) && number >= 0
    ? { label: text, value: number }
    : null
}

/**
 * Rows of the chart, in the written order. An entry without a label or with a missing, negative or
 * non-numeric value is dropped: a missing value is not drawn as zero.
 */
export function toBarChartRows(data: unknown): BarChartRow[] {
  let items = data
  if (typeof data === 'string') {
    try {
      items = JSON.parse(data)
    } catch {
      return []
    }
  }
  if (!Array.isArray(items)) {
    return []
  }
  const rows = items
    .map(toRow)
    .filter((row): row is Omit<BarChartRow, 'percent'> => row !== null)
  const max = Math.max(0, ...rows.map(row => row.value))
  return rows.map(row => ({
    ...row,
    percent: max > 0 ? (row.value / max) * 100 : 0,
  }))
}

/** `YYYY-MM-DD` read as a calendar day (UTC), any other text is shown as written. */
export function formatBarChartDate(date: string, locale: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date.trim())
  if (!match) {
    return date.trim()
  }
  const [, year, month, day] = match
  return new Intl.DateTimeFormat(locale, {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(Number(year), Number(month) - 1, Number(day))))
}
