import { basename } from 'node:path'

import { useRuntimeConfig } from '#imports'

import type { EditionLanguage } from '~~/shared/utils/editions'

export interface LocalSitemapFileDescriptor {
  filePath: string
  fileName: string
  publicPath: string
}

type SitemapLocalFilesRuntimeConfig = {
  sitemapLocalFiles?: Partial<Record<EditionLanguage, unknown>>
}

const normalizeSitemapPaths = (paths: unknown): string[] => {
  if (!Array.isArray(paths)) {
    return []
  }

  return Array.from(
    new Set(
      paths
        .map(entry => (typeof entry === 'string' ? entry.trim() : ''))
        .filter((entry): entry is string => Boolean(entry))
    )
  )
}

const getRuntimeConfig = (
  runtimeConfig?: SitemapLocalFilesRuntimeConfig
): SitemapLocalFilesRuntimeConfig => {
  const config = runtimeConfig ?? useRuntimeConfig()
  return config
}

const buildPublicPath = (
  language: EditionLanguage,
  filePath: string
): LocalSitemapFileDescriptor | null => {
  const fileName = basename(filePath)

  if (!fileName) {
    return null
  }

  return {
    filePath,
    fileName,
    publicPath: `/sitemap/${language}/${fileName}`,
  }
}

export const getLocalSitemapFileDescriptors = (
  language: EditionLanguage,
  runtimeConfig?: SitemapLocalFilesRuntimeConfig
): LocalSitemapFileDescriptor[] => {
  const resolvedRuntimeConfig = getRuntimeConfig(runtimeConfig)
  const configuredPaths = resolvedRuntimeConfig.sitemapLocalFiles?.[language]
  const normalizedPaths = normalizeSitemapPaths(configuredPaths)

  const seenFileNames = new Set<string>()

  return normalizedPaths
    .map(filePath => buildPublicPath(language, filePath))
    .filter((descriptor): descriptor is LocalSitemapFileDescriptor => {
      if (!descriptor) {
        return false
      }

      if (seenFileNames.has(descriptor.fileName)) {
        return false
      }

      seenFileNames.add(descriptor.fileName)
      return true
    })
}

export const getPublicSitemapUrls = (
  language: EditionLanguage,
  origin: string,
  runtimeConfig?: SitemapLocalFilesRuntimeConfig
): string[] => {
  return getLocalSitemapFileDescriptors(language, runtimeConfig)
    .map(descriptor => {
      try {
        return new URL(descriptor.publicPath, origin).toString()
      } catch (error) {
        console.warn(
          `[Sitemap] Failed to construct URL for ${descriptor.publicPath} with origin ${origin}`,
          error
        )
        return null
      }
    })
    .filter((url): url is string => url !== null)
}

export const getLocalSitemapFilePath = (
  language: EditionLanguage,
  fileName: string,
  runtimeConfig?: SitemapLocalFilesRuntimeConfig
): string | null => {
  const descriptor = getLocalSitemapFileDescriptors(
    language,
    runtimeConfig
  ).find(entry => entry.fileName === fileName)

  return descriptor?.filePath ?? null
}
