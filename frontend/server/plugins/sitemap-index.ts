import { access } from 'node:fs/promises'

import {
  DEFAULT_EDITION,
  getEditionFromHostname,
} from '~~/shared/utils/editions'
import {
  BLOG_POSTS_SITEMAP_KEY,
  BRANDS_SITEMAP_KEY,
  EDITION_SITEMAP_FOLDERS,
  QUESTIONS_SITEMAP_KEY,
} from '~~/shared/utils/sitemap-config'
import { getLocalSitemapFileDescriptors } from '~~/server/utils/sitemap-local-files'

/** Content of `fr-FR` only: empty elsewhere, and Search Console reports an empty sitemap as an error. */
const FRENCH_ONLY_SITEMAPS = [
  BLOG_POSTS_SITEMAP_KEY,
  BRANDS_SITEMAP_KEY,
  QUESTIONS_SITEMAP_KEY,
].map(key => `/${key}.xml`)

const DEFAULT_SITEMAP_ORIGIN = 'https://nudger.fr'

type RequestOriginEvent = {
  node?: {
    req?: {
      headers?: Record<string, string | string[] | undefined>
    }
  }
}

const getFallbackRequestUrl = () =>
  new URL(
    process.env.NUXT_PUBLIC_SITE_URL ||
      process.env.NUXT_SITE_URL ||
      DEFAULT_SITEMAP_ORIGIN
  )

const getHeaderValue = (value: string | string[] | undefined) =>
  Array.isArray(value) ? value[0] : value

const getSafeRequestUrl = (event: RequestOriginEvent | undefined) => {
  const headers = event?.node?.req?.headers
  const forwardedHost = getHeaderValue(headers?.['x-forwarded-host'])
  const host = forwardedHost ?? getHeaderValue(headers?.host)
  const forwardedProtocol = getHeaderValue(headers?.['x-forwarded-proto'])
  const protocol = forwardedProtocol?.split(',')[0]?.trim() || 'https'

  return host ? new URL(`${protocol}://${host}`) : getFallbackRequestUrl()
}

export default (nitroApp: import('nitropack/types').NitroApp) => {
  nitroApp.hooks.hook('sitemap:index-resolved', async ctx => {
    let requestURL = getSafeRequestUrl(ctx.event)

    // Production bundle called on localhost (`pnpm preview`, local checks): list the URLs of the public site.
    // `pnpm dev` keeps the localhost URLs.
    if (
      process.env.NODE_ENV === 'production' &&
      (requestURL.hostname === 'localhost' ||
        requestURL.hostname === '127.0.0.1')
    ) {
      requestURL = new URL('https://nudger.fr')
    }

    const { edition } = getEditionFromHostname(requestURL.hostname)

    if (edition !== DEFAULT_EDITION) {
      ctx.sitemaps = ctx.sitemaps.filter(
        entry =>
          !FRENCH_ONLY_SITEMAPS.some(name => entry.sitemap.endsWith(name))
      )
    }

    const descriptors = getLocalSitemapFileDescriptors(
      EDITION_SITEMAP_FOLDERS[edition]
    )

    if (!descriptors.length) {
      return
    }

    const seen = new Set(ctx.sitemaps.map(entry => entry.sitemap))

    for (const descriptor of descriptors) {
      // Skip sitemaps whose backing file doesn't exist yet (e.g. before the first ui generation run)
      try {
        await access(descriptor.filePath)
      } catch {
        continue
      }

      let sitemapUrl: string
      try {
        sitemapUrl = new URL(
          descriptor.publicPath,
          requestURL.origin
        ).toString()
      } catch {
        continue
      }

      if (seen.has(sitemapUrl)) {
        continue
      }

      ctx.sitemaps.push({ sitemap: sitemapUrl })
      seen.add(sitemapUrl)
    }
  })
}
