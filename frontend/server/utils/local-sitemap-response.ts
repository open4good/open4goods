import { createReadStream } from 'node:fs'
import { access } from 'node:fs/promises'
import { basename } from 'node:path'

import { createError, sendStream, setHeader } from 'h3'
import type { H3Event } from 'h3'
import {
  EDITION_SITEMAP_FOLDERS,
  type SitemapFolder,
} from '~~/shared/utils/sitemap-config'
import { getLocalSitemapFilePath } from '~~/server/utils/sitemap-local-files'

const isSitemapFolder = (value: string | undefined): value is SitemapFolder =>
  Object.values<string | undefined>(EDITION_SITEMAP_FOLDERS).includes(value)

export const handleLocalSitemapResponse = async (
  event: H3Event,
  options: { sendBody: boolean }
) => {
  const folder = event.context.params?.language
  const fileNameParam = event.context.params?.fileName

  if (!isSitemapFolder(folder) || typeof fileNameParam !== 'string') {
    throw createError({ statusCode: 404, statusMessage: 'Sitemap not found' })
  }

  const normalizedFileName = basename(fileNameParam)

  if (!normalizedFileName) {
    throw createError({ statusCode: 404, statusMessage: 'Sitemap not found' })
  }

  const configuredFilePath = getLocalSitemapFilePath(folder, normalizedFileName)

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
