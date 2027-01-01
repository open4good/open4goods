/**
 * Choice to pass to `t(key, named, choice)` for a `singular | plural` message: 1 or 2 in the rules of the
 * language (French: singular below 2, « 0 jour », « −0,4 place »; English: 0 days, 1 day). The default rule of
 * vue-i18n 11 is the English one in every locale, and a global `pluralRules` would change the plurals of the
 * whole site (GOU-4828).
 */
export const pluralChoice = (value: number, locale: string): 1 | 2 =>
  new Intl.PluralRules(locale).select(Math.abs(value)) === 'one' ? 1 : 2
