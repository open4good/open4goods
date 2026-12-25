/**
 * Day in the language of a locale, always in the Europe/Paris zone so that the server and the browser write the same
 * text. French writes the first day of a month "1er" (charter rule E5), which `Intl` writes "1".
 */
export const formatLocalizedDay = (
  date: Date | number,
  locale: string,
  options: Pick<Intl.DateTimeFormatOptions, 'day' | 'month' | 'year'>
): string => {
  const isFrench = new Intl.Locale(locale).language === 'fr'

  return new Intl.DateTimeFormat(locale, {
    ...options,
    timeZone: 'Europe/Paris',
  })
    .formatToParts(date)
    .map(part =>
      isFrench && part.type === 'day' && part.value === '1' ? '1er' : part.value
    )
    .join('')
}
