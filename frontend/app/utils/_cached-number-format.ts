import type { Composer } from 'vue-i18n'

/** Far above the formats the pages use (a few dozen): only a bound for a process that lives for days. */
export const MAX_NUMBER_FORMATS = 200

/** Formats shared by all the renders of the process. A key holds a language and options, never the number written. */
const numberFormats = new Map<string, Intl.NumberFormat>()

const getNumberFormat = (
  locale: string,
  options: Intl.NumberFormatOptions
): Intl.NumberFormat => {
  const key = `${locale}|${JSON.stringify(options)}`
  const known = numberFormats.get(key)
  if (known) {
    return known
  }
  const format = new Intl.NumberFormat(locale, options)
  if (numberFormats.size >= MAX_NUMBER_FORMATS) {
    // The oldest entry goes first.
    numberFormats.delete(numberFormats.keys().next().value!)
  }
  numberFormats.set(key, format)
  return format
}

/** Options that vue-i18n reads itself: a format declared by name, another language, the parts of a number. */
const VUE_I18N_OPTIONS = ['key', 'locale', 'part']

const isInlineOptions = (options: unknown): options is object =>
  typeof options === 'object' &&
  options !== null &&
  !VUE_I18N_OPTIONS.some(name => name in options)

/**
 * Makes `n(value)` and `n(value, { ...Intl options })` reuse their `Intl.NumberFormat` from one render to the next
 * (GOU-5162). vue-i18n creates one at each of these calls and has no setting for it: it only keeps the formats
 * declared by name in `numberFormats`, per instance, so per request. Any other call goes to vue-i18n unchanged.
 */
export const reuseNumberFormats = (
  composer: Pick<Composer, 'n' | 'locale'>
): void => {
  const original = composer.n as (...args: unknown[]) => string
  const cached = (...args: unknown[]): string => {
    const [value, options = {}] = args
    return Number.isFinite(value) &&
      args.length <= 2 &&
      isInlineOptions(options)
      ? getNumberFormat(composer.locale.value, options).format(value as number)
      : original(...args)
  }
  composer.n = cached as Composer['n']
}
