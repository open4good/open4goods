/** Path prefix of the tracking page of a visitor question (ADR 0023). */
export const QUESTION_TRACKING_PATH = '/questions/suivi/'

const TOKEN_PLACEHOLDER = ':token'

/**
 * Replaces the tracking token of a question URL by a placeholder. The token is
 * the only credential of a request: it must reach neither a log, nor an index,
 * nor Plausible (GOU-2818). Anything that is not a tracking URL is untouched.
 */
export const redactQuestionToken = (url: string): string =>
  url.replace(/(\/questions\/suivi\/)[^/?#\s"]+/giu, `$1${TOKEN_PLACEHOLDER}`)

/** Whether a path or URL is the tracking page of a question, token included. */
export const isQuestionTrackingUrl = (url: string): boolean =>
  /\/questions\/suivi\/[^/?#\s"]+/iu.test(url)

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

/** Path of the tracking page of a question. */
export const buildQuestionTrackingPath = (token: string): string =>
  `${QUESTION_TRACKING_PATH}${encodeURIComponent(token)}`
