/**
 * Name (category, criterion) as written inside a sentence: lower case, except
 * in German, where every noun keeps its capital ("Kühlschränke").
 * For display only: a comparison or a filter key lowercases on its own.
 */
export const nameInSentence = (name: string, locale: string): string => {
  if (/^de\b/i.test(locale)) {
    return name
  }

  try {
    return name.toLocaleLowerCase(locale)
  } catch {
    // Invalid language tag.
    return name.toLowerCase()
  }
}
