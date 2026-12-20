/** Beta access for the content review (no Playwright import: unit-tested). The values are never printed. */

/** Origin that receives the beta secrets; no other origin (CDN, analytics) gets them. */
export const BETA_ORIGIN = 'https://beta.nudger.fr'
export const BETA_ACCESS_HEADER = 'X-Nudger-Beta-Access'

export interface BetaAccess {
  /** Extra headers for requests to BETA_ORIGIN: the access token, from BETA_ACCESS_TOKEN. */
  headers: Record<string, string>
}

/** The access token only: the beta no longer accepts Basic auth (GOU-3905). */
export const betaAccess = (
  env: Record<string, string | undefined> = process.env
): BetaAccess => {
  const token = env.BETA_ACCESS_TOKEN
  return { headers: token ? { [BETA_ACCESS_HEADER]: token } : {} }
}

/** True when the URL is served by the beta origin. */
export const isBetaUrl = (url: string): boolean => {
  try {
    return new URL(url).origin === BETA_ORIGIN
  } catch {
    return false
  }
}
