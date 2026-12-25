import { createError, defineEventHandler } from 'h3'

import {
  getEditionLanguage,
  isEditionLive,
  resolveEdition,
} from '~~/shared/utils/editions'

const SITEMAP_PATH_PATTERN =
  /^\/sitemap(?:_index\.xml|\.xml|\/(?:(?<language>[a-z]{2})\/)?)/

/** A closed edition has no sitemap, and a host serves only the files of its own language (ADR 0025). */
export default defineEventHandler(event => {
  const match = SITEMAP_PATH_PATTERN.exec(event.path)

  if (!match) {
    return
  }

  const { headers } = event.node.req
  const { edition } = resolveEdition(
    headers['x-forwarded-host'] ?? headers.host,
    { logUnknownHost: false }
  )
  const language = match.groups?.language

  if (
    !isEditionLive(edition) ||
    (language && language !== getEditionLanguage(edition))
  ) {
    throw createError({ statusCode: 404, statusMessage: 'Sitemap not found' })
  }
})
