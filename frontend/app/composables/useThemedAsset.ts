import { computed, shallowRef, toValue, watchEffect, type MaybeRef } from 'vue'
import { useTheme } from 'vuetify'

import {
  resolveThemeAssetPath,
  THEME_ASSETS_FALLBACK,
  themeAssets,
  type ThemeAssetKey,
} from '~~/config/theme/assets'
import {
  themePreferenceFromVuetifyName,
  type ThemeName,
} from '~~/shared/constants/theme'

import darkLogoUrl from '../assets/themes/dark/logo-brand-gradient.svg'
import lightLogoUrl from '../assets/themes/light/logo.svg'

export type ThemedAssetIndex = Record<string, string>
export type ThemedAssetLoaderIndex = Record<string, () => Promise<string>>

const rawAssetLoaders = import.meta.glob(
  '../assets/themes/**/*.{png,jpg,jpeg,svg,webp,avif,ico}',
  {
    import: 'default',
  }
) as Record<string, () => Promise<string>>

// The logos are part of the entry, so that the server HTML and the hydration both have their URL at the first render
// (GOU-4894). Only them: an eager asset weighs on every page.
const logoIndex: ThemedAssetIndex = {
  'light/logo.svg': lightLogoUrl,
  'dark/logo-brand-gradient.svg': darkLogoUrl,
}

const normalizePath = (filePath: string): string =>
  filePath
    .replace(/\\/g, '/')
    .replace(/^.*assets\/themes\//, '')
    .replace(/^\//, '')

const themedAssetLoaders: ThemedAssetLoaderIndex = Object.entries(
  rawAssetLoaders
).reduce(
  (acc, [filePath, loader]) => ({
    ...acc,
    [normalizePath(filePath)]: loader,
  }),
  {}
)

export const resolveThemedAssetUrlFromIndex = (
  relativePath: string | string[],
  themeName: ThemeName,
  index: ThemedAssetIndex,
  fallbackTheme: ThemeName = THEME_ASSETS_FALLBACK
): string | undefined => {
  const sanitizedPaths = (
    Array.isArray(relativePath) ? relativePath : [relativePath]
  ).map(path => path.replace(/^\//, ''))

  const candidates = sanitizedPaths.flatMap(path => [
    `${themeName}/${path}`,
    `common/${path}`,
    `${fallbackTheme}/${path}`,
  ])

  const result = candidates.reduce<string | undefined>(
    (resolved, candidate) => {
      if (resolved) {
        return resolved
      }
      return index[candidate]
    },
    undefined
  )

  return result
}

export const resolveThemedAssetLoaderFromIndex = (
  relativePath: string | string[],
  themeName: ThemeName,
  index: ThemedAssetLoaderIndex,
  fallbackTheme: ThemeName = THEME_ASSETS_FALLBACK
): (() => Promise<string>) | undefined => {
  const sanitizedPaths = (
    Array.isArray(relativePath) ? relativePath : [relativePath]
  ).map(path => path.replace(/^\//, ''))

  const candidates = sanitizedPaths.flatMap(path => [
    `${themeName}/${path}`,
    `common/${path}`,
    `${fallbackTheme}/${path}`,
  ])

  return candidates.reduce<(() => Promise<string>) | undefined>(
    (resolved, candidate) => {
      if (resolved) {
        return resolved
      }
      return index[candidate]
    },
    undefined
  )
}

const useCurrentThemeName = () => {
  const vuetifyTheme = useTheme()

  return computed<ThemeName>(() =>
    themePreferenceFromVuetifyName(
      vuetifyTheme.global.name.value,
      THEME_ASSETS_FALLBACK
    )
  )
}

export const loadThemedAssetUrl = async (
  relativePath: string | string[],
  themeName: ThemeName
): Promise<string | undefined> => {
  const loader = resolveThemedAssetLoaderFromIndex(
    relativePath,
    themeName,
    themedAssetLoaders,
    THEME_ASSETS_FALLBACK
  )

  return loader ? await loader() : undefined
}

export const useThemedAsset = (
  relativePath: MaybeRef<string | string[] | undefined>
) => {
  const themeName = useCurrentThemeName()
  const assetUrl = shallowRef('')
  let requestId = 0

  watchEffect(async () => {
    const currentRequestId = ++requestId
    const path = toValue(relativePath)

    if (
      !path ||
      (Array.isArray(path) && path.every(entry => !entry.trim().length)) ||
      (typeof path === 'string' && !path.trim().length)
    ) {
      assetUrl.value = ''
      return
    }

    const resolved = await loadThemedAssetUrl(path, themeName.value)

    if (currentRequestId === requestId) {
      assetUrl.value = resolved ?? ''
    }
  })

  return assetUrl
}

export const useThemeAsset = (assetKey: MaybeRef<ThemeAssetKey>) => {
  const themeName = useCurrentThemeName()
  const assetUrl = shallowRef('')
  let requestId = 0

  watchEffect(async () => {
    const currentRequestId = ++requestId
    const key = toValue(assetKey)
    if (!key) {
      assetUrl.value = ''
      return
    }

    const candidates: string[] = []

    const fromTheme = resolveThemeAssetPath(key, themeName.value)
    const fromCommon = themeAssets.common?.[key]
    const fallback = themeAssets[THEME_ASSETS_FALLBACK]?.[key]

    if (fromTheme) candidates.push(fromTheme)
    if (fromCommon) candidates.push(fromCommon)
    if (fallback) candidates.push(fallback)

    const uniqueCandidates = Array.from(new Set(candidates))

    if (!uniqueCandidates.length) {
      assetUrl.value = ''
      return
    }

    const resolved = await loadThemedAssetUrl(uniqueCandidates, themeName.value)

    if (currentRequestId === requestId) {
      assetUrl.value = resolved ?? ''
    }
  })

  return assetUrl
}

const useLogoUrl = (assetKey: 'logo' | 'footerLogo') => {
  const themeName = useCurrentThemeName()

  return computed(
    () =>
      resolveThemedAssetUrlFromIndex(
        resolveThemeAssetPath(assetKey, themeName.value) ?? [],
        themeName.value,
        logoIndex
      ) ?? ''
  )
}

export const useLogoAsset = () => useLogoUrl('logo')

export const useFooterLogoAsset = () => useLogoUrl('footerLogo')

export const useFaviconAsset = () => useThemeAsset('favicon')

export const useHeroBackgroundAsset = () => useThemeAsset('heroBackground')
