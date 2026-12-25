import { isNumericValue } from './_number-formatting'

/**
 * Optional plural ending of a unit: letters in brackets, right after a letter ("an(s)", "Jahr(e)").
 * Same rule as `ProductFactualSummaryService.Formats` in front-api, without its lookbehind, that Safari
 * reads since 16.4 only.
 */
const OPTIONAL_PLURAL = /(\p{L})\((\p{L}+)\)/gu

const singularOf = (unit: string) => unit.replace(OPTIONAL_PLURAL, '$1')
const pluralOf = (unit: string) => unit.replace(OPTIONAL_PLURAL, '$1$2')

/** True when the unit is a word written with an optional plural ending ("an(s)"). */
export const hasOptionalPlural = (unit: string): boolean =>
  singularOf(unit) !== unit

/**
 * Agrees a unit with its value, in the plural rule of the locale: "an(s)" is "an" below 2 in French,
 * "Jahr(e)" is "Jahr" for 1 only in German. A unit without optional ending ("kWh/an") and the unit of a
 * value that is not a number are returned unchanged.
 *
 * @param unit unit or suffix of the attribute
 * @param value value shown before the unit, a number or its plain text ("2", "1.5")
 * @param locale page locale
 */
export const resolveOptionalPlural = (
  unit: string,
  value: number | string | null | undefined,
  locale: string
): string => {
  if (!hasOptionalPlural(unit) || !isNumericValue(value)) {
    return unit
  }

  const count = Math.abs(Number(String(value).replace(',', '.')))
  return new Intl.PluralRules(locale).select(count) === 'one'
    ? singularOf(unit)
    : pluralOf(unit)
}

/** True when the text already ends with the unit, in any of its forms ("2 ans" for "an(s)"). */
export const endsWithUnit = (text: string, unit: string): boolean => {
  const lowerText = text.toLocaleLowerCase()
  return [unit, singularOf(unit), pluralOf(unit)].some(form =>
    lowerText.endsWith(form.toLocaleLowerCase())
  )
}
