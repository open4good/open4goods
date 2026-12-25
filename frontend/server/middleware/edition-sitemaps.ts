import { createError, defineEventHandler } from 'h3'

import { isEditionLive, resolveEdition } from '~~/shared/utils/editions'
import { EDITION_SITEMAP_FOLDERS } from '~~/shared/utils/sitemap-config'

const SITEMAP_PATH_PATTERN =
  /^\/sitemap(?:_index\.xml|\.xml|\/(?:(?<folder>[^/?]+)\/)?)/

/** A closed edition has no sitemap, and a host serves only its own files (ADR 0025). */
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
  const folder = match.groups?.folder

  if (
    !isEditionLive(edition) ||
    (folder && folder !== EDITION_SITEMAP_FOLDERS[edition])
  ) {
    throw createError({ statusCode: 404, statusMessage: 'Sitemap not found' })
  }
})
