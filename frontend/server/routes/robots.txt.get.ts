import { defineEventHandler, setHeader } from 'h3'

import {
  getEditionOrigin,
  isEditionLive,
  resolveEdition,
  type Edition,
} from '~~/shared/utils/editions'
import { getLocalizedPathPrefix } from '~~/shared/utils/localized-routes'

import { resolveVerifiedCrawlers } from '../utils/google-crawler'

/** The tracking page of a question carries its token in the path (GOU-2818). */
const getDisallowedPaths = (edition: Edition): string[] => [
  '/contrib/',
  `${getLocalizedPathPrefix('questions-suivi-token', edition)}/`,
]

const group = (userAgent: string, disallowed: string[]) => [
  `User-agent: ${userAgent}`,
  'Allow: /',
  ...disallowed.map(path => `Disallow: ${path}`),
  '',
]

/**
 * A crawler follows only the most specific group naming it and then ignores
 * `*`: each verified crawler group (Storebot-Google by default, GOU-4563)
 * repeats every `*` rule but /contrib/, which /contrib/ opens to it once its
 * IP is verified as Google's.
 *
 * A closed edition announces no sitemap but disallows nothing more: a crawler must read its `noindex` (ADR 0025).
 */
export const buildRobotsTxt = (
  crawlers: string[],
  edition: Edition
): string => {
  const disallowedPaths = getDisallowedPaths(edition)
  const origin = isEditionLive(edition) ? getEditionOrigin(edition) : null

  return [
    ...group('*', disallowedPaths),
    ...crawlers.flatMap(crawler =>
      group(
        crawler,
        disallowedPaths.filter(path => path !== '/contrib/')
      )
    ),
    ...(origin ? [`Sitemap: ${origin}/sitemap_index.xml`, ''] : []),
  ].join('\n')
}

export default defineEventHandler(event => {
  setHeader(event, 'Content-Type', 'text/plain; charset=utf-8')

  const { edition } = resolveEdition(
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  )

  return buildRobotsTxt(resolveVerifiedCrawlers(event), edition)
})
