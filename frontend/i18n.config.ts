export default defineI18nConfig(() => ({
  legacy: false,
  locale: 'fr-FR',
  // A text missing in the language of an edition stays missing: never another language (ADR 0025).
  fallbackLocale: false,
  missingWarn: false,
  fallbackWarn: false,
  warnHtmlMessage: false,
}))
