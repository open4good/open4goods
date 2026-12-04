// Release dates are shown in the site's time zone: an implicit zone differs between the
// UTC server and the visitor's browser and breaks hydration.
const RELEASE_TIME_ZONE = 'Europe/Paris'

export const formatReleaseDate = (isoDate: string, locale: string): string =>
  new Intl.DateTimeFormat(locale, {
    dateStyle: 'long',
    timeZone: RELEASE_TIME_ZONE,
  }).format(new Date(isoDate))
