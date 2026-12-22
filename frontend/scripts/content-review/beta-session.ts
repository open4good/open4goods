/**
 * Playwright context for the beta: access header, then the read-only service session that opens the admin pages
 * (GOU-4879). Reusable by any Playwright script (no Playwright import: unit-tested with a fake context). Procedure:
 * docs/operations/beta-service-login.md. Neither token is ever printed, not even by an error.
 */
import { BETA_ORIGIN, betaAccess, isBetaUrl } from './beta-access.ts'

export const SERVICE_TOKEN_HEADER = 'X-Service-Token'
export const SERVICE_LOGIN_URL = `${BETA_ORIGIN}/auth/service`

type Env = Record<string, string | undefined>

interface InterceptedRoute {
  request(): { headers(): Record<string, string> }
  continue(options: { headers: Record<string, string> }): Promise<void>
}

/** Subset of Playwright's BrowserContext used here. */
export interface BetaBrowserContext {
  route(
    url: (url: URL) => boolean,
    handler: (route: InterceptedRoute) => Promise<void>
  ): Promise<unknown>
  request: {
    post(
      url: string,
      options: { headers: Record<string, string>; maxRedirects: number }
    ): Promise<{ status(): number }>
  }
}

/** Adds the beta access headers to the requests sent to the beta origin only. */
const routeBetaHeaders = async (
  context: BetaBrowserContext,
  headers: Record<string, string>
) => {
  if (!Object.keys(headers).length) return
  await context.route(
    url => isBetaUrl(url.href),
    route =>
      route.continue({ headers: { ...route.request().headers(), ...headers } })
  )
}

/** Opens the service session: the context keeps its cookie, 30 minutes at most. */
const openServiceSession = async (
  context: BetaBrowserContext,
  token: string,
  headers: Record<string, string>
) => {
  let status: number
  try {
    // context.request does not go through context.route: it needs the access header itself. No redirect is followed,
    // so the token never reaches another origin.
    const response = await context.request.post(SERVICE_LOGIN_URL, {
      headers: { ...headers, [SERVICE_TOKEN_HEADER]: token },
      maxRedirects: 0,
    })
    status = response.status()
  } catch {
    // Playwright writes the request headers in its error message: never pass it on, even as a cause.
    throw new Error('Beta service login failed: no response')
  }
  if (status !== 204) {
    throw new Error(`Beta service login failed: HTTP ${status}`)
  }
}

/**
 * Prepares a new browser context before its first navigation to `url`. The service session is opened only when
 * `NUDGER_BETA_SERVICE_TOKEN` is set and `url` is on the beta.
 */
export const prepareBetaContext = async (
  context: BetaBrowserContext,
  url: string,
  env: Env = process.env
): Promise<void> => {
  const { headers } = betaAccess(env)
  await routeBetaHeaders(context, headers)
  const token = env.NUDGER_BETA_SERVICE_TOKEN?.trim()
  if (token && isBetaUrl(url)) await openServiceSession(context, token, headers)
}
