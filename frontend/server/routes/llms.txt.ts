import { createError, defineEventHandler, setHeader } from 'h3'

import { DEFAULT_EDITION, resolveEdition } from '~~/shared/utils/editions'

/** `llms.txt` describes nudger.fr in French: the other editions have none. Every method, `HEAD` included. */
export default defineEventHandler(async event => {
  const { headers } = event.node.req
  const { edition } = resolveEdition(
    headers['x-forwarded-host'] ?? headers.host,
    { logUnknownHost: false }
  )

  if (edition !== DEFAULT_EDITION) {
    throw createError({ statusCode: 404, statusMessage: 'Not found' })
  }

  setHeader(event, 'Content-Type', 'text/plain; charset=utf-8')

  return useStorage('assets:server').getItemRaw('llms.txt')
})
