/** Beta access for the content review (no Playwright import: unit-tested). The values are never printed. */

/** Origin that receives the beta secrets; no other origin (CDN, analytics) gets them. */
export const BETA_ORIGIN = 'https://beta.nudger.fr'
export const BETA_ACCESS_HEADER = 'X-Nudger-Beta-Access'

export interface BetaAccess {
  /** Extra headers for requests to BETA_ORIGIN: the access token, from BETA_ACCESS_TOKEN. */
  headers: Record<string, string>
  /** Basic auth for BETA_ORIGIN, from BETA_BASIC_AUTH (user:password). */
  httpCredentials?: { username: string; password: string; origin: string }
}

/** Token first, Basic auth as the fallback; both are used together during the transition (GOU-3902). */
export const betaAccess = (
  env: Record<string, string | undefined> = process.env
): BetaAccess => {
  const token = env.BETA_ACCESS_TOKEN
  const headers: Record<string, string> = token
    ? { [BETA_ACCESS_HEADER]: token }
    : {}
  const raw = env.BETA_BASIC_AUTH
  if (!raw) return { headers }
  const sep = raw.indexOf(':')
  if (sep < 0) throw new Error('BETA_BASIC_AUTH must be user:password')
  return {
    headers,
    httpCredentials: {
      username: raw.slice(0, sep),
      password: raw.slice(sep + 1),
      origin: BETA_ORIGIN,
    },
  }
}

/** True when the URL is served by the beta origin. */
export const isBetaUrl = (url: string): boolean => {
  try {
    return new URL(url).origin === BETA_ORIGIN
  } catch {
    return false
  }
}
