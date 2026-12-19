import { defineEventHandler, setHeader } from 'h3'

import { resolveVerifiedCrawlers } from '../utils/google-crawler'

const DISALLOWED_PATHS = ['/contrib/', '/questions/suivi/']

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
 */
export const buildRobotsTxt = (crawlers: string[]): string =>
  [
    ...group('*', DISALLOWED_PATHS),
    ...crawlers.flatMap(crawler =>
      group(
        crawler,
        DISALLOWED_PATHS.filter(path => path !== '/contrib/')
      )
    ),
    'Sitemap: https://nudger.fr/sitemap_index.xml',
    '',
  ].join('\n')

export default defineEventHandler(event => {
  setHeader(event, 'Content-Type', 'text/plain; charset=utf-8')

  return buildRobotsTxt(resolveVerifiedCrawlers(event))
})
