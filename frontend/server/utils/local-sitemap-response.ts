import { createReadStream } from 'node:fs'
import { access } from 'node:fs/promises'
import { basename } from 'node:path'

import { createError, sendStream, setHeader } from 'h3'
import type { H3Event } from 'h3'
import type { EditionLanguage } from '~~/shared/utils/editions'
import { getLocalSitemapFilePath } from '~~/server/utils/sitemap-local-files'

// The path of these files carries the language, `/sitemap/fr/…`: a public URL, kept.
const isSitemapLanguage = (
  value: string | undefined
): value is EditionLanguage => value === 'fr' || value === 'de'

export const handleLocalSitemapResponse = async (
  event: H3Event,
  options: { sendBody: boolean }
) => {
  const language = event.context.params?.language
  const fileNameParam = event.context.params?.fileName

  if (!isSitemapLanguage(language) || typeof fileNameParam !== 'string') {
    throw createError({ statusCode: 404, statusMessage: 'Sitemap not found' })
  }

  const normalizedFileName = basename(fileNameParam)

  if (!normalizedFileName) {
    throw createError({ statusCode: 404, statusMessage: 'Sitemap not found' })
  }

  const configuredFilePath = getLocalSitemapFilePath(
    language,
    normalizedFileName
  )

  if (!configuredFilePath) {
    throw createError({
      statusCode: 404,
      statusMessage: 'Sitemap not configured',
    })
  }

  try {
    await access(configuredFilePath)
  } catch (error) {
    throw createError({
      statusCode: 404,
      statusMessage: 'Sitemap file missing',
      cause: error,
    })
  }

  setHeader(event, 'Content-Type', 'application/xml')

  if (!options.sendBody) {
    return null
  }

  return sendStream(event, createReadStream(configuredFilePath))
}
