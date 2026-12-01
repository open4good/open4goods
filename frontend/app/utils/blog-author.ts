/**
 * Bylines that name the Nudger team rather than a person (GOU-3254). Structured data declares them
 * as the site `Organization`; any other byline is a `Person`.
 */
const ORGANIZATION_BYLINES = new Set(["l'équipe nudger"])

const normalizeByline = (value: string) =>
  value.trim().replace(/’/g, "'").toLocaleLowerCase('fr')

export const isOrganizationAuthor = (author: string | null | undefined) =>
  typeof author === 'string' &&
  ORGANIZATION_BYLINES.has(normalizeByline(author))
