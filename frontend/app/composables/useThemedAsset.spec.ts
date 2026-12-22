import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, type Ref } from 'vue'
import { useTheme } from 'vuetify'
import { mountSuspended } from '@nuxt/test-utils/runtime'

import {
  resolveThemeAssetPath,
  THEME_ASSETS_FALLBACK,
} from '~~/config/theme/assets'
import {
  DESIGN_V1_THEME_NAMES,
  type ThemeName,
} from '~~/shared/constants/theme'
import {
  resolveThemedAssetLoaderFromIndex,
  resolveThemedAssetUrlFromIndex,
  useFooterLogoAsset,
  useLogoAsset,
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

// Logo a component reads during its setup in the Vuetify theme of a preference: what the server renders and what
// the client hydrates from, before any promise resolves (GOU-4894).
const readLogoInSetup = async (
  useLogo: () => Ref<string>,
  themeName: ThemeName
) => {
  let previousTheme = ''
  let theme: ReturnType<typeof useTheme> | undefined
  let url = ''
  const Probe = defineComponent({
    setup() {
      theme = useTheme()
      previousTheme = theme.global.name.value
      void theme.change(DESIGN_V1_THEME_NAMES[themeName])
      url = useLogo().value
      return () => h('span')
    },
  })

  try {
    await mountSuspended(Probe)
    return svgFromDataUri(url).toLowerCase()
  } finally {
    if (theme && previousTheme) {
      await theme.change(previousTheme)
    }
  }
}

// The coral logos of the dark theme are gone (GOU-4203). Before GOU-3963, footerLogo pointed to
// placeholders/logo-footer.svg, absent from every theme: the footer showed
// common/placeholders/asset-missing.svg ("MISSING ASSET", #d1434b).
describe.each([
  { name: 'useLogoAsset (GOU-3888)', useLogo: useLogoAsset },
  { name: 'useFooterLogoAsset (GOU-3963)', useLogo: useFooterLogoAsset },
])('$name', ({ useLogo }) => {
  it.each([
    { themeName: 'light', stops: ['#00d19f', '#008879'] },
    { themeName: 'dark', stops: ['#00de9f', '#00a1c2'] },
  ] as const)(
    'has the $themeName logo as soon as setup',
    async ({ themeName, stops }) => {
      const svg = await readLogoInSetup(useLogo, themeName)

      stops.forEach(stop => expect(svg).toContain(stop))
      expect(svg).not.toContain('missing asset')
      expect(svg).not.toContain('#ff8479')
    }
  )
})

describe('useThemeAsset', () => {
  it('loads the asset of the theme after setup, then the one of a new theme', async () => {
    let theme: ReturnType<typeof useTheme> | undefined
    let asset: Ref<string> | undefined
    let urlInSetup: string | undefined
    const Probe = defineComponent({
      setup() {
        theme = useTheme()
        void theme.change(DESIGN_V1_THEME_NAMES.light)
        asset = useThemeAsset('heroBackground')
        urlInSetup = asset.value
        return () => h('span', asset?.value)
      },
    })

    await mountSuspended(Probe)
    expect(urlInSetup).toBe('')
    await vi.waitFor(() =>
      expect(asset?.value).toContain('light/hero-background')
    )

    await theme?.change(DESIGN_V1_THEME_NAMES.dark)
    // `hero-background.svg` is inlined, the light one is a WebP file.
    await vi.waitFor(() => expect(asset?.value).toContain('data:image/svg+xml'))
    expect(svgFromDataUri(asset?.value ?? '').toLowerCase()).not.toContain(
      'missing asset'
    )
    await theme?.change(DESIGN_V1_THEME_NAMES.light)
  })
})
