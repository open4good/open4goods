import { describe, expect, it } from 'vitest'

import { resolveThemedAssetUrlFromIndex } from '~~/app/composables/useThemedAsset'
import { THEME_NAMES } from '~~/shared/constants/theme'

import {
  designV1ThemeAssets,
  resolveThemeAssetPath,
  THEME_ASSETS_FALLBACK,
  themeAssets,
  type ThemeAssetKey,
} from './assets'

// Same files as the lazy index of useThemedAsset: present here means loadable by useThemeAsset.
const themeFiles = Object.keys(
  import.meta.glob(
    '../../app/assets/themes/**/*.{png,jpg,jpeg,svg,webp,avif,ico}'
  )
).map(filePath => filePath.replace(/^.*assets\/themes\//, ''))

const themeFileIndex = Object.fromEntries(
  themeFiles.map(filePath => [filePath, filePath])
)

const ASSET_MISSING = 'common/placeholders/asset-missing.svg'

// Every entry of the light and dark themes, flag designV1Enabled off and on.
const configuredEntries = THEME_NAMES.flatMap(themeName =>
  [false, true].flatMap(designV1Enabled => {
    const keys = new Set([
      ...Object.keys(themeAssets[themeName]),
      ...(designV1Enabled
        ? Object.keys(designV1ThemeAssets[themeName] ?? {})
        : []),
    ]) as Set<ThemeAssetKey>

    return [...keys].map(key => ({
      themeName,
      designV1Enabled,
      key,
      path: resolveThemeAssetPath(key, themeName, designV1Enabled) ?? '',
    }))
  })
)

describe('THEME_ASSETS (GOU-3963)', () => {
  it('finds the theme files', () => {
    expect(themeFiles).toContain('light/logo.svg')
    expect(themeFiles).toContain(ASSET_MISSING)
  })

  it.each(configuredEntries)(
    '$themeName, designV1Enabled $designV1Enabled: $key ($path) points to a file of app/assets/themes',
    ({ themeName, path }) => {
      const resolved = resolveThemedAssetUrlFromIndex(
        path,
        themeName,
        themeFileIndex,
        THEME_ASSETS_FALLBACK
      )

      expect(resolved).toBeDefined()
      expect(resolved).not.toBe(ASSET_MISSING)
    }
  )
})
