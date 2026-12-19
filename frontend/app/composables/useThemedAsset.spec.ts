import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { useTheme } from 'vuetify'
import { mountSuspended } from '@nuxt/test-utils/runtime'

import {
  resolveThemeAssetPath,
  THEME_ASSETS_FALLBACK,
  type ThemeAssetKey,
} from '~~/config/theme/assets'
import {
  DESIGN_V1_THEME_NAMES,
  type ThemeName,
} from '~~/shared/constants/theme'
import {
  resolveThemedAssetLoaderFromIndex,
  resolveThemedAssetUrlFromIndex,
  useThemeAsset,
} from './useThemedAsset'

describe('useThemedAsset utilities', () => {
  const assetIndex = {
    'light/logo-new.png': '/_nuxt/light-logo-new.png',
    'common/hero-background.svg': '/_nuxt/common-hero.svg',
    'light/hero-background.svg': '/_nuxt/light-hero.svg',
  }

  it('returns a theme-specific asset when present', () => {
    const resolved = resolveThemedAssetUrlFromIndex(
      'logo-new.png',
      'light',
      assetIndex,
      THEME_ASSETS_FALLBACK
    )

    expect(resolved).toBe('/_nuxt/light-logo-new.png')
  })

  it('falls back to common assets when theme-specific files are missing', () => {
    const resolved = resolveThemedAssetUrlFromIndex(
      'hero-background.svg',
      'dark',
      assetIndex,
      THEME_ASSETS_FALLBACK
    )

    expect(resolved).toBe('/_nuxt/common-hero.svg')
  })

  it('falls back to the configured default theme when nothing else matches', () => {
    const resolved = resolveThemedAssetUrlFromIndex(
      'logo-new.png',
      'dark',
      assetIndex,
      THEME_ASSETS_FALLBACK
    )

    expect(resolved).toBe('/_nuxt/light-logo-new.png')
  })

  it('resolves a lazy asset loader without loading unrelated candidates', async () => {
    const commonLoader = vi.fn(async () => '/_nuxt/common-hero.svg')
    const lightLoader = vi.fn(async () => '/_nuxt/light-hero.svg')
    const loader = resolveThemedAssetLoaderFromIndex(
      'hero-background.svg',
      'dark',
      {
        'common/hero-background.svg': commonLoader,
        'light/hero-background.svg': lightLoader,
      },
      THEME_ASSETS_FALLBACK
    )

    expect(loader).toBe(commonLoader)
    expect(lightLoader).not.toHaveBeenCalled()
    expect(await loader?.()).toBe('/_nuxt/common-hero.svg')
    expect(commonLoader).toHaveBeenCalledTimes(1)
  })
})

describe('useThemeAsset', () => {
  it('resolves a header background during setup, so SSR renders it (GOU-3586)', async () => {
    let urlAtSetup = ''
    const Probe = defineComponent({
      setup() {
        const asset = useThemeAsset('searchBackground')
        // Read before any await: what the server render would see.
        urlAtSetup = asset.value
        return () => h('span', asset.value)
      },
    })

    await mountSuspended(Probe)

    expect(urlAtSetup).toMatch(/search.*\.svg/)
  })
})

describe('resolveThemeAssetPath (GOU-3888)', () => {
  it('uses the brand gradient logo in dark (GOU-4203)', () => {
    expect(resolveThemeAssetPath('logo', 'dark')).toBe(
      'logo-brand-gradient.svg'
    )
    expect(resolveThemeAssetPath('footerLogo', 'dark')).toBe(
      'logo-brand-gradient.svg'
    )
  })

  it('leaves the light theme and other assets unchanged', () => {
    expect(resolveThemeAssetPath('logo', 'light')).toBe('logo.svg')
    expect(resolveThemeAssetPath('favicon', 'dark')).toBe(
      'placeholders/favicon.svg'
    )
  })
})

// Small SVGs are inlined as data URIs: URL-encoded, or base64 when they hold <text>
// (asset-missing.svg), so the file content can be checked.
const svgFromDataUri = (url: string) => {
  const base64Prefix = 'data:image/svg+xml;base64,'
  return url.startsWith(base64Prefix)
    ? atob(url.slice(base64Prefix.length))
    : decodeURIComponent(url)
}

// Mounts useThemeAsset(key) in the Vuetify theme of a preference and returns the loaded SVG.
const mountThemeAsset = async (key: ThemeAssetKey, themeName: ThemeName) => {
  let previousTheme = ''
  let theme: ReturnType<typeof useTheme> | undefined
  let asset: ReturnType<typeof useThemeAsset> | undefined
  const Probe = defineComponent({
    setup() {
      theme = useTheme()
      previousTheme = theme.global.name.value
      void theme.change(DESIGN_V1_THEME_NAMES[themeName])
      asset = useThemeAsset(key)
      return () => h('span', asset?.value)
    },
  })

  try {
    await mountSuspended(Probe)
    await vi.waitFor(() => expect(asset?.value).not.toBe(''))
    await nextTick()
    return svgFromDataUri(asset?.value ?? '').toLowerCase()
  } finally {
    if (theme && previousTheme) {
      await theme.change(previousTheme)
    }
  }
}

describe('useLogoAsset (GOU-3888)', () => {
  // The coral logos of the dark theme are gone (GOU-4203).
  it('loads the brand gradient file in dark', async () => {
    const url = await mountThemeAsset('logo', 'dark')
    expect(url).toContain('#00de9f')
    expect(url).toContain('#00a1c2')
    expect(url).not.toContain('#ff8479')
  })
})

// Before GOU-3963, footerLogo pointed to placeholders/logo-footer.svg, absent from every theme:
// the footer showed common/placeholders/asset-missing.svg ("MISSING ASSET", #d1434b).
describe('useFooterLogoAsset (GOU-3963)', () => {
  it.each([
    { themeName: 'light', stop: '#00d19f' },
    { themeName: 'dark', stop: '#00de9f' },
  ] as const)(
    'loads a logo, never the missing-asset placeholder ($themeName)',
    async ({ themeName, stop }) => {
      const url = await mountThemeAsset('footerLogo', themeName)

      expect(url).not.toContain('missing asset')
      expect(url).not.toContain('#d1434b')
      expect(url).toContain(stop)
    }
  )
})
