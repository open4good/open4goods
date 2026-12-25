import {
  getLocalizedPathPrefixes,
  resolveLocalizedRoutePath,
} from './localized-routes'

/**
 * Tracking page of a visitor question (ADR 0023), in every edition: the host is not read here, so that a token is
 * redacted whatever the host map says.
 */
const TRACKING_URL_SOURCE = `(${getLocalizedPathPrefixes('questions-suivi-token').join('|')})/[^/?#\\s"]+`
const TRACKING_URL_PATTERN = new RegExp(TRACKING_URL_SOURCE, 'iu')
const TRACKING_URLS_PATTERN = new RegExp(TRACKING_URL_SOURCE, 'giu')

const TOKEN_PLACEHOLDER = ':token'

/**
 * Replaces the tracking token of a question URL by a placeholder. The token is
 * the only credential of a request: it must reach neither a log, nor an index,
 * nor Plausible (GOU-2818). Anything that is not a tracking URL is untouched.
 */
export const redactQuestionToken = (url: string): string =>
  url.replace(TRACKING_URLS_PATTERN, `$1/${TOKEN_PLACEHOLDER}`)

/** Whether a path or URL is the tracking page of a question, token included. */
export const isQuestionTrackingUrl = (url: string): boolean =>
  TRACKING_URL_PATTERN.test(url)

/** Same as {@link redactQuestionToken} for a Plausible request body (`u` and `r` fields). */
export const redactPlausibleBody = (body: string): string => {
  try {
    const payload = JSON.parse(body) as Record<string, unknown>
    for (const key of ['u', 'r']) {
      if (typeof payload[key] === 'string') {
        payload[key] = redactQuestionToken(payload[key])
      }
    }
    return JSON.stringify(payload)
  } catch {
    return body
  }
}

/** Path of the tracking page of a question, in the edition of `locale`. */
export const buildQuestionTrackingPath = (
  token: string,
  locale: string
): string =>
  resolveLocalizedRoutePath('questions-suivi-token', locale, { token })
