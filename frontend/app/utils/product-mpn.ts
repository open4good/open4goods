/**
 * Picks the `mpn` published in the Product JSON-LD (GOU-3843).
 *
 * `externalIds.mpn` gathers the "reference" columns of every merchant feed, and some of them hold
 * a category ("TV LED/LCD"), a title ("TV LED HD CELED32HD26B7 32 pouces Noir") or a seller name
 * ("OCStore", "Super10count"). A wrong `mpn` in the structured data is worse than none, so a
 * candidate is published only when it matches the product model or looks like a part number:
 * - one token: 3 to 40 letters, digits or `. / _ + -`, no whitespace;
 * - at least one digit (seller names such as "Arboremedia" or "OCStore" have none);
 * - no run of 4 lowercase letters (words such as "Super10count" or "123consommables").
 * A candidate equal to the model, spaces and punctuation ignored, comes first. None left: no `mpn`.
 */

const PART_NUMBER_PATTERN = /^[A-Za-z0-9][A-Za-z0-9./_+-]{2,39}$/
const DIGIT_PATTERN = /\d/
const LOWERCASE_WORD_PATTERN = /[a-z]{4,}/

const comparableReference = (value: string): string =>
  value.replace(/[^A-Za-z0-9]/g, '').toUpperCase()

/** True when the value has the shape of a manufacturer part number. */
export const isPlausibleMpn = (value: string): boolean => {
  const candidate = value.trim()
  return (
    PART_NUMBER_PATTERN.test(candidate) &&
    DIGIT_PATTERN.test(candidate) &&
    !LOWERCASE_WORD_PATTERN.test(candidate)
  )
}

/** The first candidate equal to the model, else the first plausible one, else undefined. */
export const selectPublishableMpn = (
  candidates: readonly string[],
  model?: string | null
): string | undefined => {
  const values = candidates
    .map(candidate => candidate.trim())
    .filter(candidate => candidate.length > 0)
  const comparableModel = model ? comparableReference(model) : ''

  if (comparableModel.length > 0) {
    const sameAsModel = values.find(
      candidate => comparableReference(candidate) === comparableModel
    )
    if (sameAsModel) {
      return sameAsModel
    }
  }

  return values.find(isPlausibleMpn)
}
