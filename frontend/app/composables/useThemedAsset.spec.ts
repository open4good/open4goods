import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { useTheme } from 'vuetify'
import { mountSuspended } from '@nuxt/test-utils/runtime'

import {
  resolveThemeAssetPath,
  THEME_ASSETS_FALLBACK,
  type ThemeAssetKey,
} from '~~/config/theme/assets'
import type { ThemeName } from '~~/shared/constants/theme'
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
  it('keeps the current dark logos while designV1Enabled is off', () => {
    expect(resolveThemeAssetPath('logo', 'dark', false)).toBe('logo.svg')
    expect(resolveThemeAssetPath('footerLogo', 'dark', false)).toBe('logo.svg')
  })

  it('uses the brand gradient logo in dark when designV1Enabled is on', () => {
    expect(resolveThemeAssetPath('logo', 'dark', true)).toBe(
      'logo-brand-gradient.svg'
    )
    expect(resolveThemeAssetPath('footerLogo', 'dark', true)).toBe(
      'logo-brand-gradient.svg'
    )
  })

  it('leaves the light theme and other assets unchanged', () => {
    expect(resolveThemeAssetPath('logo', 'light', true)).toBe('logo.svg')
    expect(resolveThemeAssetPath('favicon', 'dark', true)).toBe(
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

// Mounts useThemeAsset(key) in a theme, flag designV1Enabled set, and returns the loaded SVG.
const mountThemeAsset = async (
  key: ThemeAssetKey,
  themeName: ThemeName,
  designV1Enabled: boolean
) => {
  const config = useRuntimeConfig()
  const previous = config.public.designV1Enabled
  config.public.designV1Enabled = designV1Enabled
  let previousTheme = ''
  let theme: ReturnType<typeof useTheme> | undefined
  let asset: ReturnType<typeof useThemeAsset> | undefined
  const Probe = defineComponent({
    setup() {
      theme = useTheme()
      previousTheme = theme.global.name.value
      theme.global.name.value = themeName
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
    config.public.designV1Enabled = previous
    if (theme && previousTheme) {
      theme.global.name.value = previousTheme
    }
  }
}

describe('useLogoAsset under designV1Enabled (GOU-3888)', () => {
  const mountLogo = (designV1Enabled: boolean) =>
    mountThemeAsset('logo', 'dark', designV1Enabled)

  it('loads the brand gradient file in dark when the flag is on', async () => {
    const url = await mountLogo(true)
    expect(url).toContain('#00de9f')
    expect(url).toContain('#00a1c2')
    expect(url).not.toContain('#ff8479')
  })

  it('loads the current dark logo when the flag is off', async () => {
    const url = await mountLogo(false)
    expect(url).toContain('#ff8479')
    expect(url).not.toContain('#00de9f')
  })
})

// Before GOU-3963, footerLogo pointed to placeholders/logo-footer.svg, absent from every theme:
// the footer showed common/placeholders/asset-missing.svg ("MISSING ASSET", #d1434b).
describe('useFooterLogoAsset (GOU-3963)', () => {
  it.each([
    { themeName: 'light', designV1Enabled: false, stop: '#00d19f' },
    { themeName: 'light', designV1Enabled: true, stop: '#00d19f' },
    { themeName: 'dark', designV1Enabled: false, stop: '#ff8479' },
    { themeName: 'dark', designV1Enabled: true, stop: '#00de9f' },
  ] as const)(
    'loads a logo, never the missing-asset placeholder ($themeName, designV1Enabled $designV1Enabled)',
    async ({ themeName, designV1Enabled, stop }) => {
      const url = await mountThemeAsset(
        'footerLogo',
        themeName,
        designV1Enabled
      )

      expect(url).not.toContain('missing asset')
      expect(url).not.toContain('#d1434b')
      expect(url).toContain(stop)
    }
  )
})
