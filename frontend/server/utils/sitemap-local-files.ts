import { basename } from 'node:path'

import { useRuntimeConfig } from '#imports'

import type { SitemapFolder } from '~~/shared/utils/sitemap-config'

export interface LocalSitemapFileDescriptor {
  filePath: string
  fileName: string
  publicPath: string
}

type SitemapLocalFilesRuntimeConfig = {
  sitemapLocalFiles?: Partial<Record<SitemapFolder, unknown>>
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
  folder: SitemapFolder,
  filePath: string
): LocalSitemapFileDescriptor | null => {
  const fileName = basename(filePath)

  if (!fileName) {
    return null
  }

  return {
    filePath,
    fileName,
    publicPath: `/sitemap/${folder}/${fileName}`,
  }
}

export const getLocalSitemapFileDescriptors = (
  folder: SitemapFolder,
  runtimeConfig?: SitemapLocalFilesRuntimeConfig
): LocalSitemapFileDescriptor[] => {
  const resolvedRuntimeConfig = getRuntimeConfig(runtimeConfig)
  const configuredPaths = resolvedRuntimeConfig.sitemapLocalFiles?.[folder]
  const normalizedPaths = normalizeSitemapPaths(configuredPaths)

  const seenFileNames = new Set<string>()

  return normalizedPaths
    .map(filePath => buildPublicPath(folder, filePath))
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
  folder: SitemapFolder,
  origin: string,
  runtimeConfig?: SitemapLocalFilesRuntimeConfig
): string[] => {
  return getLocalSitemapFileDescriptors(folder, runtimeConfig)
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
  folder: SitemapFolder,
  fileName: string,
  runtimeConfig?: SitemapLocalFilesRuntimeConfig
): string | null => {
  const descriptor = getLocalSitemapFileDescriptors(folder, runtimeConfig).find(
    entry => entry.fileName === fileName
  )

  return descriptor?.filePath ?? null
}
