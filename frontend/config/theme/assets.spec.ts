import { describe, expect, it } from 'vitest'

import { resolveThemedAssetUrlFromIndex } from '~~/app/composables/useThemedAsset'
import { THEME_NAMES } from '~~/shared/constants/theme'

import {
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

// Every entry of the light and dark assets.
const configuredEntries = THEME_NAMES.flatMap(themeName =>
  (Object.keys(themeAssets[themeName]) as ThemeAssetKey[]).map(key => ({
    themeName,
    key,
    path: resolveThemeAssetPath(key, themeName) ?? '',
  }))
)

describe('THEME_ASSETS (GOU-3963)', () => {
  it('finds the theme files', () => {
    expect(themeFiles).toContain('light/logo.svg')
    expect(themeFiles).toContain(ASSET_MISSING)
  })

  it.each(configuredEntries)(
    '$themeName: $key ($path) points to a file of app/assets/themes',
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
