import { defineEventHandler, sendRedirect } from 'h3'

import { resolveEdition } from '~~/shared/utils/editions'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

/** Former English search route, still linked by the installed apps: 301 to the search page of the edition. */
export default defineEventHandler(event => {
  const { headers, url = '' } = event.node.req
  const { edition } = resolveEdition(
    headers['x-forwarded-host'] ?? headers.host
  )
  const queryIndex = url.indexOf('?')
  const query = queryIndex === -1 ? '' : url.slice(queryIndex)

  return sendRedirect(
    event,
    `${resolveLocalizedRoutePath('search', edition)}${query}`,
    301
  )
})
