import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { expect, test, type Page, type Route } from '@playwright/test'
import { ChromiumFreezeError } from './chromium-freeze'
import { scrollThrough } from './scroll-through'
import { readContrastFailures } from './text-contrast'

/**
 * Checks of page-matrix.spec.ts (GOU-4809): one function per check of the four specs it replaces (page banner,
 * dark theme, theme switch, app bar corners), assertions unchanged. A check stops at its first failed assertion;
 * the matrix still runs the next ones. The contrast readings differ on purpose (exclusions, opacity, gradients).
 */
export type Theme = 'light' | 'dark'

export interface Visit {
  page: Page
  path: string
  width: number
  /** Theme the page must end up in. */
  theme: Theme
  /** Theme the server must render: the one of the cookie, light without cookie. */
  serverTheme: Theme
  status: number | undefined
  /** Server HTML, read only for the checks that declare `readsHtml`. */
  html: string
}

export interface Check {
  title: string
  run: (visit: Visit) => Promise<void>
  readsHtml?: boolean
}

export const THEME_COOKIE = 'open4goods-preferred-theme'
export const NOT_FOUND_PATH = '/cette-page-nexiste-pas-gou4007'
export const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'

const THEME_CLASSES = {
  light: 'v-theme--nudger-v1',
  dark: 'v-theme--dark-v1',
} as const

// ---------------------------------------------------------------------------------------------------------------
// Theme of the page (GOU-3961, GOU-4089)

// Theme class of the root, and the background variable seen by the root and by `:root`: a mixed page
// has the class of one theme and the `:root` variables of the other.
const readTheme = (page: Page) =>
  page.evaluate(() => {
    const app = document.querySelector('.v-application')!
    const variable = (element: Element) =>
      getComputedStyle(element).getPropertyValue('--v-theme-background').trim()
    return {
      classes: [...app.classList].filter(name => name.startsWith('v-theme--')),
      appBackground: variable(app),
      rootBackground: variable(document.documentElement),
    }
  })

export const expectWholePage = async (page: Page, theme: Theme) => {
  await expect
    .poll(async () => (await readTheme(page)).classes)
    .toEqual([THEME_CLASSES[theme]])
  const { appBackground, rootBackground } = await readTheme(page)
  expect(appBackground).toBe(rootBackground)
}

/** Clicks the theme button: the one of the header, or the last line of the drawer on a mobile (GOU-5114). */
export const switchTheme = async (page: Page, theme: Theme) => {
  const name = `Passer au thème ${theme === 'dark' ? 'sombre' : 'clair'}`
  const inHeader = page.getByTestId('hero-theme-toggle')
  if (await inHeader.isVisible()) {
    await expect(inHeader).toHaveAccessibleName(name)
    await inHeader.click()
    // Out of the button, its tooltip does not cover the page.
    await page.mouse.move(0, 400)
    return
  }
  await page.getByRole('button', { name: 'Ouvrir le menu' }).click()
  const inDrawer = page.getByTestId('mobile-theme-toggle')
  await expect(inDrawer).toHaveText(name)
  await inDrawer.click()
  // The drawer stays open and follows the theme.
  await expect(inDrawer).toHaveText(
    `Passer au thème ${theme === 'dark' ? 'clair' : 'sombre'}`
  )
  expect(await elementsLeftIn(page, theme, '.mobile-menu')).toEqual([])
  await page.getByRole('button', { name: 'Fermer le menu' }).click()
  await expect(inDrawer).not.toBeInViewport()
}

const otherTheme = (theme: Theme): Theme =>
  theme === 'dark' ? 'light' : 'dark'

/** Elements that carry the class of the other theme. */
const elementsLeftIn = (page: Page, theme: Theme, scope = 'body') =>
  page.evaluate(
    selector =>
      [...document.querySelectorAll(selector)].map(
        element =>
          `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 3).join('.')}`
      ),
    `${scope} .${THEME_CLASSES[otherTheme(theme)]}`
  )

// Theme classes inside the alternatives section, scrolled into view so that it hydrates: sections hydrated on
// scroll (`hydrateOnVisible`) keep the server HTML until then (GOU-4089). The cards are plain HTML (GOU-5558): they
// take the theme of their nearest themed ancestor, counted with the Vuetify components inside the section.
export const expectAlternativesTheme = async (page: Page, theme: Theme) => {
  const section = page.locator('#alternatives')
  await section.scrollIntoViewIfNeeded()
  await expect(section.locator('.product-card').first()).toBeVisible()
  await expect
    .poll(() =>
      section.evaluate(element => [
        ...new Set(
          [
            element
              .querySelector('.product-card')
              ?.closest('[class*="v-theme--"]'),
            ...element.querySelectorAll('[class*="v-theme--"]'),
          ]
            .flatMap(node => (node ? [...node.classList] : []))
            .filter(name => name.startsWith('v-theme--'))
        ),
      ])
    )
    .toEqual([THEME_CLASSES[theme]])
}

// Stop colour that only one of the two header logos holds: a filled `src` of the other theme is a defect too.
const LOGO_STOPS = { light: '00d19f', dark: '00de9f' } as const
const LOGO_SELECTOR = 'img.main-logo'

/**
 * Logo of the header (GOU-4894): the server HTML carries it, in the theme the server rendered, and hydration keeps
 * that `src`. A dark system without cookie gets the light one from the server, then the dark one with the page.
 */
const headerLogo = async ({ page, theme, serverTheme, html }: Visit) => {
  // Parsed, not matched: the server writes the quotes of the data URI as entities.
  const serverSrc = await page.evaluate(
    ([source, selector]) =>
      new DOMParser()
        .parseFromString(source, 'text/html')
        .querySelector(selector)
        ?.getAttribute('src') ?? null,
    [html, LOGO_SELECTOR] as const
  )
  expectServerTheme(html, serverTheme)
  expect(serverSrc, 'logo of the server HTML').toContain(
    LOGO_STOPS[serverTheme]
  )

  // Hydrated, not only loaded: before that, the DOM is the server HTML itself.
  await page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })
  await expectWholePage(page, theme)
  const logo = page.locator(LOGO_SELECTOR)
  await expect(logo).toHaveCount(1)
  if (serverTheme === theme) {
    expect(await logo.getAttribute('src')).toBe(serverSrc)
  } else {
    await expect(logo).toHaveAttribute('src', new RegExp(LOGO_STOPS[theme]))
  }
  // Polled: a new `src` is decoded a moment later.
  await expect
    .poll(
      () => logo.evaluate(image => (image as HTMLImageElement).naturalWidth),
      { message: 'logo decoded' }
    )
    .toBeGreaterThan(0)
}

const themeCookie = async (page: Page) =>
  (await page.context().cookies()).find(cookie => cookie.name === THEME_COOKIE)
    ?.value ?? null

export const expectServerTheme = (html: string, theme: Theme) =>
  expect(/class="v-application([^"]*)"/.exec(html)?.[1] ?? '').toContain(
    THEME_CLASSES[theme]
  )

// Navigates and returns the HTML the server sent for the document. The body is kept from the
// intercepted fetch, not read from the browser afterwards: Chromium drops the body of a document the
// page has navigated away from, and `response.text()` after `networkidle` then fails (GOU-3995).
export const gotoAndReadHtml = async (page: Page, path: string) => {
  let html: string | undefined
  const handler = async (route: Route) => {
    const request = route.request()
    if (
      html !== undefined ||
      !request.isNavigationRequest() ||
      request.frame() !== page.mainFrame()
    ) {
      return route.fallback()
    }
    const response = await route.fetch()
    html = await response.text()
    await route.fulfill({ response })
  }
  const matcher = (url: URL) => url.pathname === path
  await page.route(matcher, handler)
  try {
    const response = await page.goto(path, { waitUntil: 'networkidle' })
    if (html === undefined) {
      throw new Error(
        `The navigation to ${path} was not intercepted (from service worker: ${response?.fromServiceWorker()})`
      )
    }
    return { status: response?.status(), html }
  } finally {
    await page.unroute(matcher, handler)
  }
}

/** The server cannot know the system preference: it renders the first page light, the client switches it. */
const darkSystem = async ({ page, path, width, status, html }: Visit) => {
  expect(status).toBe(200)
  expectServerTheme(html, 'light')
  await expectWholePage(page, 'dark')
  expect(await themeCookie(page)).toBe('dark')
  await test.info().attach(`dark${path.replace(/\W/g, '-')}${width}`, {
    body: await page.screenshot(),
    contentType: 'image/png',
  })
}

/** The cookie stored by the first page gets the next one rendered dark by the server, without any switch. */
const nextPageDark = async ({ page, path }: Visit) => {
  const next = await gotoAndReadHtml(page, path)
  expect(next.status).toBe(200)
  expectServerTheme(next.html, 'dark')
  await expectWholePage(page, 'dark')
}

const lightSystem = async ({ page }: Visit) => {
  await expectWholePage(page, 'light')
  expect(await themeCookie(page)).toBeNull()
}

const cookieWins = async ({ page, theme, html }: Visit) => {
  expectServerTheme(html, theme)
  await expectWholePage(page, theme)
  expect(await themeCookie(page)).toBe(theme)
}

const alternatives = async ({ page }: Visit) => {
  await expectWholePage(page, 'dark')
  await expectAlternativesTheme(page, 'dark')
}

/**
 * Each alternative card stays inside its frame (GOU-5010): a grid sized by its content was wider than the frame on a
 * phone, and `overflow: hidden` cut both sides without widening the page. No row is left with fewer cards.
 */
const alternativesFit = async ({ page }: Visit) => {
  const frame = page.locator('.product-alternatives__grid')
  await frame.scrollIntoViewIfNeeded()
  await expect(frame.locator('.product-card').first()).toBeVisible()
  await expect
    .poll(() =>
      frame.evaluate(element => {
        const { left, right } = element.getBoundingClientRect()
        return [...element.querySelectorAll('.product-card')]
          .map(card => card.getBoundingClientRect())
          .filter(card => card.left < left - 0.5 || card.right > right + 0.5)
          .map(
            card =>
              `card ${Math.round(card.left)}-${Math.round(card.right)}, frame ${Math.round(left)}-${Math.round(right)}`
          )
      })
    )
    .toEqual([])
  // The 6 products of the stub, every row full (GOU-5109).
  const rows = await frame.evaluate(element => {
    const tops = [
      ...element.querySelectorAll('.category-product-card-col'),
    ].map(card => (card as HTMLElement).offsetTop)
    return [...new Set(tops)].map(
      top => tops.filter(other => other === top).length
    )
  })
  expect(rows.reduce((total, row) => total + row, 0)).toBe(6)
  expect(new Set(rows).size, `cards per row: ${rows}`).toBe(1)
}

/**
 * On each slide of the partners carousel (GOU-5281), every card stays inside the frame on its four sides and shows
 * its whole name, in two rows at most. The frame keeps the same height from one slide to the next.
 */
const partnersFit = async ({ page }: Visit) => {
  const frame = page.locator('.partners-affiliation .v-carousel')
  const slides = frame.locator('.v-window-item')
  await frame.scrollIntoViewIfNeeded()
  // The cards of the server HTML are regrouped for the width of the screen once mounted.
  await expect(frame.locator('.v-window__right')).toBeVisible()
  const count = await slides.count()
  expect(count).toBeGreaterThan(1)

  const heights = new Set<number>()
  let cards = 0
  for (let index = 0; index < count; index++) {
    if (index > 0) {
      await frame.locator('.v-window__right').click()
    }
    await expect(slides.nth(index)).toHaveClass(/v-window-item--active/)
    await expect(frame.locator('[class*="-transition-"]')).toHaveCount(0)
    const slide = await frame.evaluate(element => {
      const box = element.getBoundingClientRect()
      const active = element.querySelector('.v-window-item--active')!
      const surfaces = [
        ...active.querySelectorAll<HTMLElement>(
          '.partners-affiliation__card-surface'
        ),
      ]
      return {
        height: Math.round(box.height),
        cards: surfaces.length,
        rows: new Set(surfaces.map(card => card.closest('article')!.offsetTop))
          .size,
        cut: surfaces
          .filter(card => {
            const { left, right, top, bottom } = card.getBoundingClientRect()
            // A hovered card is lifted by 4 px, inside the padding of the slide.
            return (
              left < box.left - 0.5 ||
              right > box.right + 0.5 ||
              top < box.top - 0.5 ||
              bottom > box.bottom + 0.5 ||
              card.scrollWidth > card.clientWidth ||
              card.scrollHeight > card.clientHeight
            )
          })
          .map(card => card.querySelector('h3')!.textContent!.trim()),
      }
    })
    expect(slide.cut, `cards cut on slide ${index + 1}`).toEqual([])
    expect(slide.rows).toBeLessThanOrEqual(2)
    heights.add(slide.height)
    cards += slide.cards
  }
  // The 30 partners of the stub.
  expect(cards).toBe(30)
  expect([...heights], 'heights of the frame').toHaveLength(1)
}

// Scope attributes (`data-v-…`) of the scoped styles that apply to an element.
const scopeIds = (page: Page, selector: string) =>
  page
    .locator(selector)
    .first()
    .evaluate(element =>
      element.getAttributeNames().filter(name => name.startsWith('data-v-'))
    )

/**
 * A section rendered through a fragment (`VThemeProvider`) loses the scope attribute of the page on its root
 * element, and with it the page styles of that root (GOU-4087).
 */
const lateScopes = async ({ page }: Visit) => {
  const pageScope = await scopeIds(page, '.category-page__filters-cta')
  expect(pageScope).toHaveLength(1)
  expect(await scopeIds(page, '.category-page__assistant-cta')).toEqual(
    expect.arrayContaining(pageScope)
  )
  await expect(
    page.locator('.category-page__assistant-cta').first()
  ).not.toHaveCSS('box-shadow', 'none')
  expect(await scopeIds(page, '.category-page__pagination')).toEqual(
    expect.arrayContaining(pageScope)
  )

  const sidebarScope = await scopeIds(page, '.category-page__filters-extra')
  expect(sidebarScope).toHaveLength(1)
  expect(await scopeIds(page, '.category-page__documentation-block')).toEqual(
    expect.arrayContaining(sidebarScope)
  )
}

const HOME_CATEGORIES = '.home-banner .category-illustrated-grid__card:visible'

// WCAG contrast of each rated category in the home banner: computed text colour over the card fills, composited
// down to the first opaque one.
const cardContrasts = (page: Page) =>
  page.locator(HOME_CATEGORIES).evaluateAll(cards => {
    // Chromium writes some computed colours as `color(srgb r g b / a)`, channels from 0 to 1.
    const rgba = (value: string) => {
      const scale = value.startsWith('color(srgb') ? 255 : 1
      const [r = 0, g = 0, b = 0, a = 1] = (value.match(/[\d.]+/g) ?? []).map(
        Number
      )
      return { rgb: [r, g, b].map(c => c * scale), a }
    }
    const mix = (top: number[], under: number[], a: number) =>
      top.map((c, i) => c * a + under[i]! * (1 - a))
    const luminance = (rgb: number[]) =>
      rgb
        .map(c => c / 255)
        .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
        .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)

    return cards.map(card => {
      const fills: Array<ReturnType<typeof rgba>> = []
      for (
        let node: Element | null = card;
        node && (fills.at(-1)?.a ?? 0) <= 0.99;
        node = node.parentElement
      ) {
        const fill = rgba(getComputedStyle(node).backgroundColor)
        if (fill.a > 0) fills.push(fill)
      }
      const background = fills.reduceRight(
        (under, fill) => mix(fill.rgb, under, fill.a),
        [255, 255, 255]
      )
      const text = rgba(getComputedStyle(card).color)
      const [high, low] = [
        luminance(mix(text.rgb, background, text.a)),
        luminance(background),
      ].sort((x, y) => y - x)
      return {
        label: card.textContent?.trim(),
        ratio: Number(((high! + 0.05) / (low! + 0.05)).toFixed(2)),
      }
    })
  })

const underAA = (contrasts: Array<{ label?: string; ratio: number }>) =>
  contrasts.filter(({ ratio }) => ratio < 4.5)

/**
 * Rated categories in the home banner (GOU-4978), which replace the chips read here before: a text role with no class
 * kept a default colour, at 1.18:1 in dark and 1.05:1 in light (GOU-3989, GOU-4135). At rest, then with the last one
 * hovered.
 */
const homeCategories = async ({ page, theme }: Visit) => {
  await expectWholePage(page, theme)

  const cards = page.locator(HOME_CATEGORIES)
  await expect(cards.last()).toBeVisible()
  const atRest = await cardContrasts(page)
  expect(atRest.length).toBeGreaterThan(1)
  expect(underAA(atRest)).toEqual([])

  await cards.last().hover()
  await expect(cards.last()).not.toHaveCSS('box-shadow', 'none')
  expect(underAA(await cardContrasts(page))).toEqual([])
}

// ---------------------------------------------------------------------------------------------------------------
// Dark A complete (docs/design/mode-sombre.md, choices 2 and 4, GOU-3893)

// Light surfaces kept on purpose: the action colour (couleurs.md rule 2), the white frame of product photos
// (mockup `carte-produit.html`), note pastilles and score bars, loaders, and on the "Vitrine" home page the arrow of the
// EU energy label and the price marker (GOU-5946).
const KEPT_LIGHT = [
  '.product-card__media-wrapper',
  '.product-gallery-wrapper',
  '.impact-score-note__dot',
  '.impact-score-panel__fill',
  '.v-progress-linear',
  '.vitrine-product__energy',
  '.vitrine-product__gauge > span',
].join(', ')

const { themes: COLOUR_ROLES } = JSON.parse(
  readFileSync(
    resolve(process.cwd(), '../docs/design/outils/couleurs-roles.json'),
    'utf8'
  )
) as { themes: Record<string, Record<string, string>> }
const ACTION_FILLS = [
  COLOUR_ROLES['sombre-a']!['action.bg']!,
  COLOUR_ROLES['sombre-a']!['action.bg-hover']!,
]

const scrollAndSettle = async (page: Page) => {
  await scrollThrough(page)
  await page.waitForTimeout(800)
}

// An entrance transition measured half way (snackbar, reveal on scroll) blends the text with the page under it:
// wait for the running finite animations and transitions to end (GOU-4148). Loaders run forever and are skipped.
const settleAnimations = (page: Page) =>
  page.evaluate(() =>
    Promise.all(
      document
        .getAnimations()
        .filter(
          animation =>
            animation.playState === 'running' &&
            Number.isFinite(
              Number(animation.effect?.getComputedTiming().endTime ?? Infinity)
            )
        )
        .map(animation => animation.finished.catch(() => undefined))
    )
  )

// Fails on a light surface (relative luminance over 0.25) or a visible text under the WCAG 2.x AA threshold.
const expectDarkA = async (page: Page) => {
  await settleAnimations(page)
  const { result: failures, measured } = await page.evaluate(
    ({ keptLight, actionFills }) => {
      // Chromium writes some computed colours as `color(srgb r g b / a)`, channels from 0 to 1.
      const rgba = (value: string) => {
        const scale = value.startsWith('color(srgb') ? 255 : 1
        const [r = 0, g = 0, b = 0, a = 1] = (value.match(/[\d.]+/g) ?? []).map(
          Number
        )
        return { rgb: [r, g, b].map(c => c * scale), a }
      }
      const mix = (top: number[], under: number[], a: number) =>
        top.map((c, i) => c * a + under[i]! * (1 - a))
      const luminance = (rgb: number[]) =>
        rgb
          .map(c => c / 255)
          .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
          .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
      const hex = (rgb: number[]) =>
        `#${rgb.map(c => Math.round(c).toString(16).padStart(2, '0')).join('')}`.toUpperCase()
      const opacity = (element: Element) => {
        let value = 1
        for (
          let node: Element | null = element;
          node;
          node = node.parentElement
        ) {
          value *= Number(getComputedStyle(node).opacity)
        }
        return value
      }
      const shown = (element: Element) =>
        element.getClientRects().length > 0 &&
        getComputedStyle(element).visibility !== 'hidden' &&
        opacity(element) > 0.35
      const label = (element: Element) =>
        `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 3).join('.')}`
      const result: string[] = []
      let measured = 0

      for (const element of document.body.querySelectorAll('*')) {
        if (
          element.closest(
            `svg, img, picture, video, iframe, canvas, ${keptLight}`
          )
        ) {
          continue
        }
        const style = getComputedStyle(element)
        const box = element.getBoundingClientRect()
        if (box.width < 6 || box.height < 6 || box.width * box.height < 150) {
          continue
        }

        // Light surface: a fill, or a stop of a gradient, that a dark theme should not paint.
        const fills = [
          style.backgroundColor,
          ...(style.backgroundImage.match(/rgba?\([^)]+\)/g) ?? []),
        ].map(rgba)
        const light = fills.find(
          fill =>
            fill.a >= 0.35 &&
            luminance(fill.rgb) > 0.25 &&
            !actionFills.includes(hex(fill.rgb))
        )
        if (light && shown(element)) {
          result.push(`surface ${label(element)} ${hex(light.rgb)}`)
        }

        // Text: its colour blended with the opacity of its nodes, over its fills down to the first opaque one.
        const text = [...element.childNodes]
          .filter(node => node.nodeType === Node.TEXT_NODE)
          .map(node => node.textContent?.trim())
          .join('')
        if (
          !text ||
          !shown(element) ||
          element.closest(
            '[aria-hidden="true"], :disabled, [aria-disabled="true"]'
          )
        ) {
          continue
        }
        const fg = rgba(style.color)
        fg.a *= opacity(element)
        const layers: Array<ReturnType<typeof rgba>> = []
        let onImage = false
        for (
          let node: Element | null = element;
          node && (layers.at(-1)?.a ?? 0) <= 0.99;
          node = node.parentElement
        ) {
          const nodeStyle = getComputedStyle(node)
          // A gradient or a photo is measured stop by stop elsewhere (contraste-degrade.mjs).
          if (nodeStyle.backgroundImage !== 'none') onImage = true
          const fill = rgba(nodeStyle.backgroundColor)
          if (fill.a > 0) layers.push(fill)
        }
        if (onImage) continue
        measured += 1
        const bg = layers.reduceRight(
          (under, fill) => mix(fill.rgb, under, fill.a),
          [255, 255, 255]
        )
        const [high, low] = [
          luminance(mix(fg.rgb, bg, fg.a)),
          luminance(bg),
        ].sort((x, y) => y - x)
        const ratio = (high! + 0.05) / (low! + 0.05)
        const size = parseFloat(style.fontSize)
        const large =
          size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
        if (ratio < (large ? 3 : 4.5)) {
          result.push(
            `text ${label(element)} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
          )
        }
      }
      return { result, measured }
    },
    { keptLight: KEPT_LIGHT, actionFills: ACTION_FILLS }
  )
  expect(failures).toEqual([])
  // The texts are read: a page left on a gradient or an error would pass with nothing measured.
  expect(measured).toBeGreaterThan(20)
}

const darkA = async ({ page }: Visit) => {
  await expect(page.locator('.v-application')).toHaveClass(/v-theme--dark-v1/)
  await scrollAndSettle(page)
  await expectDarkA(page)
}

/**
 * Dark system, no cookie (GOU-4086): the server renders the light theme and the client switches once
 * hydrated. A section hydrated on scroll (`hydrateOnVisible`) hydrates afterwards, and Vue does not patch
 * classes at hydration: it kept the light theme class of the server HTML, like the icons of the published
 * editorial block of `/televiseurs` (`CategoryHubEditorial`, hydrated on scroll, GOU-4605). The filtered
 * listing covers the lazily hydrated filters sidebar (GOU-4088).
 */
const darkSystemHydration = async ({ page, path }: Visit) => {
  await expect(page.locator('.v-application')).toHaveClass(/v-theme--dark-v1/)
  await scrollAndSettle(page)

  if (path === '/televiseurs') {
    const hubIcons = page.locator('.category-hub__link .v-icon')
    await expect(hubIcons.first()).toBeAttached()
    for (const icon of await hubIcons.all()) {
      await expect(icon).toHaveClass(/v-theme--dark-v1/)
    }
  }
  expect(await elementsLeftIn(page, 'dark')).toEqual([])
  await expectDarkA(page)
}

const BROWSER_COLOURS = { light: '#00DE9F', dark: '#16232A' } as const

const expectBrowserColour = (page: Page, theme: Theme) =>
  expect
    .poll(() =>
      page
        .locator('meta[name="theme-color"]')
        .evaluateAll(tags => tags.map(tag => tag.getAttribute('content')))
    )
    .toEqual([BROWSER_COLOURS[theme], BROWSER_COLOURS[theme]])

/**
 * Theme button (GOU-5114): a click switches the whole page, sections hydrated late included, with the colour of the
 * browser bar. The choice holds on the next page against the system, then a click there switches it back.
 */
const themeButton = async ({ page, path, theme }: Visit) => {
  const choose = async (chosen: Theme) => {
    await switchTheme(page, chosen)
    await expectWholePage(page, chosen)
    await expectBrowserColour(page, chosen)
    await expect(page.locator(LOGO_SELECTOR)).toHaveAttribute(
      'src',
      new RegExp(LOGO_STOPS[chosen])
    )
    await scrollAndSettle(page)
    expect(await elementsLeftIn(page, chosen)).toEqual([])
    expect(await themeCookie(page)).toBe(chosen)
  }
  const other = otherTheme(theme)
  await expectWholePage(page, theme)
  await choose(other)

  const next = await gotoAndReadHtml(page, path)
  expectServerTheme(next.html, other)
  await expectWholePage(page, other)
  await expectBrowserColour(page, other)
  expect(await themeCookie(page)).toBe(other)

  await choose(theme)
}

// GOU-4139: the client error toast of `app.vue` (`useState('client-error-toast')`) shows only on an error. It is forced
// here through that state, and must keep the error state surface of couleurs.md: no light surface in dark A.
const errorToast = async ({ page, theme }: Visit) => {
  await expect(page.locator('.v-application')).toHaveClass(
    new RegExp(THEME_CLASSES[theme])
  )
  await page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })
  await page.evaluate(() => {
    const root = document.querySelector('#__nuxt') as Element & {
      __vue_app__: {
        $nuxt: { payload: { state: Record<string, unknown> } }
      }
    }
    root.__vue_app__.$nuxt.payload.state['$sclient-error-toast'] =
      'Erreur de test (GOU-4139)'
  })

  const snackbar = page.locator(
    '[data-test="client-error-toast"] .v-snackbar__wrapper'
  )
  await expect(snackbar).toBeVisible()
  const roles = COLOUR_ROLES[theme === 'dark' ? 'sombre-a' : 'clair']!
  const rgb = (hex: string) =>
    `rgb(${[1, 3, 5].map(i => Number.parseInt(hex.slice(i, i + 2), 16)).join(', ')})`
  await expect(snackbar).toHaveCSS(
    'background-color',
    rgb(roles['state.error.bg']!)
  )
  await expect(snackbar).toHaveCSS('color', rgb(roles['state.error.text']!))
  // The colours are final before the entrance transition ends: the text is measured once fully opaque.
  await expect
    .poll(() =>
      snackbar.evaluate(element => {
        let value = 1
        for (
          let node: Element | null = element;
          node;
          node = node.parentElement
        ) {
          value *= Number(getComputedStyle(node).opacity)
        }
        return value
      })
    )
    .toBe(1)
  if (theme === 'dark') {
    await expectDarkA(page)
  }
}

// ---------------------------------------------------------------------------------------------------------------
// Page banner of the DA v1 (docs/design/bandeau-en-tete.md, choice 9 A, GOU-3887)

const SEARCH_BANNER_MAX_HEIGHT = 213
// Without a query, measured with a title on two lines in the 1 200 px page column (GOU-4010). The current title takes
// one line: 209 px.
const SEARCH_NO_QUERY_BANNER_MAX_HEIGHT = 259

/**
 * White banner with a rule: one banner, one h1, no background image, the 213 px of the mockup at 1440 px on the
 * search, and every text of the banner (on the 404, of the content under it too) at AA.
 */
const banner = async ({ page, path, width }: Visit) => {
  const banner = page.getByTestId('page-banner')
  await expect(banner).toHaveCount(1)
  await expect(banner).toHaveClass(/page-banner--plain/)
  await expect(banner.locator('h1')).toHaveCount(1)
  await expect(page.locator('h1:visible')).toHaveCount(1)

  // Every crumb, "Accueil" first, is a 24 px target at least (WCAG 2.5.8, GOU-4713).
  const crumbHeights = await banner
    .locator('.category-navigation-breadcrumbs__link')
    .evaluateAll(links =>
      links.map(link => link.getBoundingClientRect().height)
    )
  if (path !== NOT_FOUND_PATH) {
    expect(crumbHeights.length).toBeGreaterThan(1)
  }
  for (const height of crumbHeights) {
    expect(height).toBeGreaterThanOrEqual(24)
  }

  const box = await banner.boundingBox()
  if (path.startsWith('/rechercher')) {
    // Without a query, the catalogue counts of the stats fixture; with one, the counts of its results.
    await expect(banner.locator('.page-banner__meta')).toContainText(
      path === '/rechercher' ? /11\s876/ : /910 non notés/
    )
  }
  // The 213 px of bandeau-en-tete.md are measured on the " lave-linge " search (GOU-4010).
  if (path === '/rechercher?q=lave-linge' && width === 1440) {
    expect(box!.height).toBeLessThanOrEqual(SEARCH_BANNER_MAX_HEIGHT)
  }
  if (path === '/rechercher' && width === 1440) {
    expect(box!.height).toBeLessThanOrEqual(SEARCH_NO_QUERY_BANNER_MAX_HEIGHT)
  }

  // Every visible text of the banner (WCAG 2.x), its colour blended with its alpha and the opacity of
  // the nodes up to its first fill, over its translucent fills composited down to the first opaque one.
  // On the 404, the content under the banner too: category chips and buttons (GOU-4141).
  const scope =
    path === NOT_FOUND_PATH
      ? page.locator('[data-testid="page-banner"], .error-page-v1')
      : banner
  if (path === NOT_FOUND_PATH) {
    await expect(scope).toHaveCount(2)
  }
  const failures = await scope.evaluateAll(roots => {
    const rgba = (value: string) => {
      const [r = 0, g = 0, b = 0, a = 1] = (value.match(/[\d.]+/g) ?? []).map(
        Number
      )
      return { rgb: [r, g, b], a }
    }
    const mix = (top: number[], under: number[], a: number) =>
      top.map((c, i) => c * a + under[i]! * (1 - a))
    const luminance = (rgb: number[]) =>
      rgb
        .map(c => c / 255)
        .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
        .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
    const result: string[] = []
    for (const element of roots.flatMap(root => [
      root,
      ...root.querySelectorAll('*'),
    ])) {
      const style = getComputedStyle(element)
      const text = [...element.childNodes]
        .filter(node => node.nodeType === Node.TEXT_NODE)
        .map(node => node.textContent?.trim())
        .join('')
      if (
        !text ||
        !element.getClientRects().length ||
        style.visibility === 'hidden'
      ) {
        continue
      }
      const fg = rgba(style.color)
      const fills: Array<ReturnType<typeof rgba>> = []
      for (
        let node: Element | null = element;
        node && (fills.at(-1)?.a ?? 0) <= 0.99;
        node = node.parentElement
      ) {
        const fill = rgba(getComputedStyle(node).backgroundColor)
        fg.a *=
          fills.length || fill.a > 0
            ? 1
            : Number(getComputedStyle(node).opacity)
        if (fill.a > 0) fills.push(fill)
      }
      const bg = fills.reduceRight(
        (under, fill) => mix(fill.rgb, under, fill.a),
        [255, 255, 255]
      )
      const [high, low] = [
        luminance(mix(fg.rgb, bg, fg.a)),
        luminance(bg),
      ].sort((x, y) => y - x)
      const ratio = (high! + 0.05) / (low! + 0.05)
      const size = parseFloat(style.fontSize)
      const large =
        size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
      if (fg.a > 0 && ratio < (large ? 3 : 4.5)) {
        result.push(
          `${element.className || element.tagName} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
        )
      }
    }
    return result
  })
  expect(failures).toEqual([])
}

/**
 * Page column of the banner (GOU-4010): its background and rule span the window, its content sits on the
 * content edge of the page column (1 200 px, 16 px gutter), 136 px at 1440 px. Under 1 216 px
 * the banner padding still sets the edge, as before: 16 px, then 24 px from 960 px. The category content (filters,
 * grid) shares the column (GOU-4020), as the content container of the PageHeader and ImpactScore pages and the
 * rated grid of `/categories` (GOU-4833), all `.page-column`, from 1145 px, Vuetify's lg breakpoint (GOU-4021).
 * Two pages are full width (choice B of GOU-4593): the category page (GOU-4714)
 * and the search page (GOU-4709); their edge is the banner padding at every width. Fails when a block of the banner, or from
 * 1 216 px the content of the page, is more than 1 px off that edge, or when the page scrolls sideways.
 */
const COLUMN_WIDTH = 1200
const COLUMN_GUTTER = 16
// Fluid content, no page column: comparison table.
const FLUID_CONTENT_PAGES = ['/comparer']
// Full width: the page column is the window (`--layout-content-max-width: 100vw`). Category page (GOU-4714)
// and search page (GOU-4709).
const FULL_WIDTH_PAGES = ['/televiseurs', '/rechercher?q=lave-linge']
const BANNER_BLOCKS = [
  '.page-banner__breadcrumbs .category-navigation-breadcrumbs__link',
  '.page-banner__title',
  '.page-banner__meta',
  '.page-banner__intro',
  // The one action.
  '.page-banner__action > *',
]
const paddingEdge = (width: number) => (width >= 960 ? 24 : 16)
const contentEdge = (width: number, fullWidth = false) =>
  fullWidth
    ? paddingEdge(width)
    : Math.max(paddingEdge(width), (width - COLUMN_WIDTH) / 2 + COLUMN_GUTTER)

const bannerColumn = async ({ page, path }: Visit) => {
  const layout = await page.evaluate(blocks => {
    const banner = document.querySelector<HTMLElement>('.page-banner')!
    const results = document.querySelector<HTMLElement>(
      '.search-page__results, .category-page__container, .page-column'
    )
    return {
      viewport: document.documentElement.clientWidth,
      overflow:
        document.documentElement.scrollWidth -
        document.documentElement.clientWidth,
      banner: banner.getBoundingClientRect().toJSON(),
      blocks: blocks.flatMap(selector => {
        const element = banner.querySelector(selector)
        return element
          ? [{ selector, left: element.getBoundingClientRect().left }]
          : []
      }),
      results: results
        ? results.getBoundingClientRect().left +
          parseFloat(getComputedStyle(results).paddingLeft)
        : null,
    }
  }, BANNER_BLOCKS)

  expect(layout.overflow).toBeLessThanOrEqual(0)
  expect(layout.banner.left).toBe(0)
  expect(layout.banner.width).toBe(layout.viewport)
  expect(layout.blocks.map(block => block.selector)).toEqual(
    expect.arrayContaining(
      path === '/televiseurs'
        ? [...BANNER_BLOCKS.slice(0, 2), '.page-banner__intro']
        : BANNER_BLOCKS.slice(0, 2)
    )
  )
  const edge = contentEdge(layout.viewport, FULL_WIDTH_PAGES.includes(path))
  for (const block of layout.blocks) {
    expect(
      Math.abs(block.left - edge),
      `${block.selector} at ${block.left} px`
    ).toBeLessThanOrEqual(1)
  }
  if (!FLUID_CONTENT_PAGES.includes(path)) {
    expect(layout.results, 'page content container').not.toBeNull()
  }
  if (layout.results !== null && layout.viewport >= 1216) {
    expect(Math.abs(layout.results - edge)).toBeLessThanOrEqual(1)
  }
}

/**
 * Legal notice (GOU-5341): its text sits on the page without a card, 72 characters a line at most, titles 2 and 3 on
 * the type scale, no text of the page under AA.
 */
const legalText = async ({ page }: Visit) => {
  const text = await page.locator('.cms-page--flat').evaluate(root => {
    const card = getComputedStyle(root.querySelector('.cms-page__content')!)
    // Size of a token of the type scale, in px.
    const probe = root.appendChild(document.createElement('span'))
    const sizeOf = (token: string) => {
      probe.style.fontSize = `var(${token})`
      return getComputedStyle(probe).fontSize
    }
    const titles = (['h2', 'h3'] as const).map((tag, index) => ({
      sizes: [
        ...new Set(
          [...root.querySelectorAll(`.cms-sandbox ${tag}`)].map(
            title => getComputedStyle(title).fontSize
          )
        ),
      ],
      expected: [sizeOf(`--font-size-title-${index + 2}`)],
    }))
    probe.remove()

    const lines = [
      ...root.querySelectorAll('.cms-sandbox p, .cms-sandbox li'),
    ].flatMap(block => {
      const rows = new Map<number, string>()
      const nodes = document.createTreeWalker(block, NodeFilter.SHOW_TEXT)
      while (nodes.nextNode()) {
        const node = nodes.currentNode as Text
        for (let index = 0; index < node.length; index++) {
          const range = document.createRange()
          range.setStart(node, index)
          range.setEnd(node, index + 1)
          const { bottom, width } = range.getBoundingClientRect()
          const row = Math.round(bottom)
          if (width > 0) rows.set(row, (rows.get(row) ?? '') + node.data[index])
        }
      }
      return [...rows.values()].map(row => row.trim())
    })
    return {
      background: card.backgroundColor,
      padding: card.padding,
      // Vuetify writes a shadow of 0 px for no elevation.
      shadow: /[1-9]\d*px/.test(card.boxShadow),
      titles,
      lines: lines.length,
      longest: lines.reduce((a, b) => (b.length > a.length ? b : a), ''),
    }
  })

  expect(text).toMatchObject({
    background: 'rgba(0, 0, 0, 0)',
    padding: '0px',
    shadow: false,
  })
  for (const { sizes, expected } of text.titles) {
    expect(sizes).toEqual(expected)
  }
  expect(text.lines).toBeGreaterThan(50)
  expect(text.longest.length, text.longest).toBeLessThanOrEqual(72)
  await expectNoContrastFailure(page)
}

/**
 * Sign-in page (GOU-5341): one sentence, and the Google button, 48 px high, on the edge of the banner column. It keeps
 * the page to come back to. No text of the page under AA.
 */
const signIn = async ({ page, width }: Visit) => {
  await expect(page.locator('.page-banner__intro')).toHaveText(
    'Connectez-vous avec votre compte Google.'
  )
  const button = page.getByTestId('google-sign-in')
  await expect(button).toHaveAttribute(
    'href',
    '/auth/google?redirect=%2Fcategories'
  )
  const box = (await button.boundingBox())!
  expect(box.height).toBe(48)
  expect(Math.abs(box.x - contentEdge(width, false))).toBeLessThanOrEqual(1)
  await expectNoContrastFailure(page)
}

/** A page left in error would pass with nothing measured. */
const expectNoContrastFailure = async (page: Page) => {
  const { failures, measured } = await readContrastFailures(page)
  expect(failures).toEqual([])
  expect(measured).toBeGreaterThan(20)
}

/**
 * Banner of `/categories/<slug>` (`CategoryNavigationHero`) on the page column, like "Parcourir les catégories" under
 * it (GOU-4955). Fails when the trail, the title of the banner or the title of the block leaves the content edge, or
 * when the page scrolls sideways.
 */
const categoryHeroColumn = async ({ page }: Visit) => {
  const layout = await page.evaluate(() => ({
    viewport: document.documentElement.clientWidth,
    overflow:
      document.documentElement.scrollWidth -
      document.documentElement.clientWidth,
    lefts: [
      '.category-navigation-breadcrumbs__list',
      '.category-navigation-hero__title',
      '.category-navigation-grid h2',
    ].map(selector => ({
      selector,
      left: document.querySelector(selector)?.getBoundingClientRect().left,
    })),
  }))

  expect(layout.overflow).toBeLessThanOrEqual(0)
  const edge = Math.max(
    16,
    (layout.viewport - COLUMN_WIDTH) / 2 + COLUMN_GUTTER
  )
  for (const { selector, left } of layout.lefts) {
    expect(left, selector).toBeDefined()
    expect(
      Math.abs(left! - edge),
      `${selector} at ${left} px`
    ).toBeLessThanOrEqual(1)
  }
}

/**
 * List view of the category page in the page column (GOU-4073), rendered by the list card B since GOU-4362
 * (`ListProductCard`). Fails when no card renders (stubbed `/products/cards`), when a card is wider than its
 * box or its grid cell, or when a price or the compare button leaves the card or its price box: they would be cut.
 */
const listCards = async ({ page }: Visit) => {
  const cards = page.locator('.list-product-card')
  await expect(cards.first()).toBeVisible()

  const layout = await cards.evaluateAll(elements => {
    const failures: string[] = []
    elements.forEach((card, index) => {
      const box = card.getBoundingClientRect()
      const cell = card
        .closest('.list-product-grid__cell')!
        .getBoundingClientRect()
      const outside = (inner: DOMRect, outer: DOMRect) =>
        inner.left < outer.left - 0.5 || inner.right > outer.right + 0.5
      if (card.scrollWidth > card.clientWidth) {
        failures.push(
          `card ${index}: ${card.scrollWidth - card.clientWidth} px wider than its box`
        )
      }
      if (outside(box, cell)) failures.push(`card ${index}: out of its cell`)
      for (const part of card.querySelectorAll(
        '.product-price-rows__amount, .list-product-card__compare'
      )) {
        const rect = part.getBoundingClientRect()
        const priceBox = part.closest('.product-price-rows')
        if (
          outside(rect, box) ||
          (priceBox && outside(rect, priceBox.getBoundingClientRect())) ||
          part.scrollWidth > part.clientWidth
        ) {
          failures.push(`card ${index}: ${part.className} cut`)
        }
      }
    })
    return {
      cards: elements.length,
      prices: elements.filter(card =>
        card.querySelector('.product-price-rows__amount')
      ).length,
      failures,
    }
  })

  expect(layout.cards).toBeGreaterThan(0)
  // The stubbed cards all carry a new offer: a card without its price would hide a cut.
  expect(layout.prices).toBe(layout.cards)
  expect(layout.failures).toEqual([])
}

const RESERVED_PLACES_NOTE = '[data-testid="results-note-reserved-places"]'
/** Categories whose first places the stub reserves (`/category/tv` of stub-front-api.mjs). */
const RESERVED_PLACES_PATHS = ['/televiseurs']

/**
 * First places reserved to well documented products (GOU-5766): the sentence is in the server HTML, once, between
 * the list bar and the first product, and hydration keeps it there without a mismatch. The ranking criteria link
 * stays under the list and its pagination (GOU-4817). A category without the rule has no sentence. The sort the
 * browser picks afterwards is covered by CategoryPage.spec.ts.
 */
const reservedPlaces = async ({ page, path, html }: Visit) => {
  const firstCard = html.indexOf('class="list-product-card')
  const marker = 'data-testid="results-note-reserved-places"'
  // Counted, not split: a failed length check would print the whole page.
  const noteCount = html.split(marker).length - 1
  const notePosition = html.indexOf(marker)
  expect(firstCard).toBeGreaterThan(0)
  const rankingLink = html.indexOf('data-testid="results-note-ranking-link"')
  expect(rankingLink, 'ranking link under the list').toBeGreaterThan(
    Math.max(
      html.lastIndexOf('class="list-product-card'),
      html.lastIndexOf('class="category-pagination')
    )
  )
  if (!RESERVED_PLACES_PATHS.includes(path)) {
    expect(noteCount, 'reserved places sentence in the server HTML').toBe(0)
    await expect(page.locator(RESERVED_PLACES_NOTE)).toHaveCount(0)
    return
  }
  expect(noteCount, 'reserved places sentence in the server HTML').toBe(1)
  expect(html.indexOf('class="category-results-toolbar')).toBeLessThan(
    notePosition
  )
  expect(notePosition).toBeLessThan(firstCard)

  // Loaded again to hear the console from the start of the hydration.
  const mismatches: string[] = []
  page.on('console', message => {
    if (/hydration|mismatch/i.test(message.text())) {
      mismatches.push(message.text())
    }
  })
  await page.reload({ waitUntil: 'networkidle' })
  const note = page.locator(RESERVED_PLACES_NOTE)
  await expect(note).toHaveCount(1)
  await expect(note).toBeVisible()
  const noteBox = (await note.boundingBox())!
  const cardBox = (await page
    .locator('.list-product-card')
    .first()
    .boundingBox())!
  expect(noteBox.y + noteBox.height).toBeLessThanOrEqual(cardBox.y)
  expect(mismatches).toEqual([])
}

/**
 * Comparator on a phone (GOU-4981): a card and a value per product, side by side, in every row. Fails when the values of
 * a row stack up, when a word of a value, a label or a model is cut or leaves its cell, when a link or a button of the
 * page content is under 24 px, or when the page overflows.
 */
const compareColumns = async ({ page, path }: Visit) => {
  const count = path.split('Vs').length
  await expect(page.locator('.compare-products__card')).toHaveCount(count)

  const layout = await page.evaluate(() => {
    const failures: string[] = []
    const rows = [...document.querySelectorAll('.compare-grid__row')]
    for (const row of rows) {
      const label = row.querySelector('.compare-grid__feature')!.textContent
      const cells = [...row.querySelectorAll('.compare-grid__value')].map(
        cell => cell.getBoundingClientRect()
      )
      if (new Set(cells.map(({ top }) => Math.round(top))).size !== 1) {
        failures.push(`${label}: values stacked`)
      }
    }
    for (const text of document.querySelectorAll(
      '.compare-grid__value-text, .compare-grid__feature-label, .compare-products__model'
    )) {
      const cell = text
        .closest('.compare-grid__value, .compare-grid__row, li')!
        .getBoundingClientRect()
      const walker = document.createTreeWalker(text, NodeFilter.SHOW_TEXT)
      while (walker.nextNode()) {
        const node = walker.currentNode
        for (const { 0: word, index } of node.textContent!.matchAll(
          /[^\s/-]+/g
        )) {
          const range = document.createRange()
          range.setStart(node, index)
          range.setEnd(node, index + word.length)
          const boxes = [...range.getClientRects()]
          if (new Set(boxes.map(({ top }) => Math.round(top))).size > 1) {
            failures.push(`${word}: cut`)
          }
          if (boxes.some(({ right }) => right > cell.right + 1)) {
            failures.push(`${word}: out of its cell`)
          }
        }
      }
    }
    for (const target of document.querySelectorAll(
      '.compare-page a, .compare-page button'
    )) {
      const { width, height } = target.getBoundingClientRect()
      if (width > 0 && (width < 24 || height < 24)) {
        failures.push(`${target.className}: ${width} x ${height} px`)
      }
    }
    const { scrollWidth, clientWidth } = document.documentElement
    if (scrollWidth > clientWidth) failures.push('the page overflows')
    return { rows: rows.length, failures }
  })

  expect(layout.rows).toBeGreaterThan(0)
  expect(layout.failures).toEqual([])
}

/**
 * Error page of the DA v1 (GOU-4007): a 404 keeps its status in SSR, its search field becomes the action of
 * the banner and the category links follow the banner. Fails when the search or the categories move, when
 * the old status card is still rendered, or when the hydrated app bar hides the title of the banner, or when the
 * categories leave its content edge.
 */
const notFoundLayout = async ({ page, status }: Visit) => {
  expect(status).toBe(404)

  const banner = page.getByTestId('page-banner')
  await expect(banner.locator('h1')).toHaveText(
    'Nous ne trouvons pas cette page'
  )
  await expect(
    banner.locator('.page-banner__action').getByTestId('error-page-search')
  ).toHaveAttribute('action', '/rechercher')
  await expect(page.locator('.error-page__status-card')).toHaveCount(0)

  const categories = page.getByTestId('error-page-categories')
  expect(await categories.locator('a').count()).toBeGreaterThan(0)
  await expect(
    banner.locator('[data-testid="error-page-categories"]')
  ).toHaveCount(0)
  const [appBarBox, titleBox, bannerBox, categoriesBox] = await Promise.all([
    page.locator('.main-menu-app-bar').boundingBox(),
    banner.locator('h1').boundingBox(),
    banner.boundingBox(),
    categories.boundingBox(),
  ])
  expect(titleBox!.y).toBeGreaterThanOrEqual(appBarBox!.y + appBarBox!.height)
  expect(categoriesBox!.y).toBeGreaterThanOrEqual(
    bannerBox!.y + bannerBox!.height
  )
  expect(Math.abs(categoriesBox!.x - titleBox!.x)).toBeLessThanOrEqual(1)
}

/**
 * Placeholder of the 404 search (GOU-4147): Vuetify dims it to 0.38 (light) and 0.5 (dark), 1.85:1 and
 * 3.29:1 in the v1 themes. Fails when the placeholder of the focused, empty field, its colour blended with its
 * alpha and opacity over the fills of the field composited down to the first opaque one, is under 4.5:1, or
 * when the placeholder shows under the label of the field before the focus.
 */
const notFoundPlaceholder = async ({ page }: Visit) => {
  const input = page.locator(
    '[data-testid="error-page-search"] input[name="q"]'
  )
  // Before the focus the label sits in the field: Vuetify hides the placeholder under it.
  expect(
    await input.evaluate(
      element => getComputedStyle(element, '::placeholder').opacity
    )
  ).toBe('0')
  await input.click()
  await expect(input).toBeFocused()
  await expect(input).toHaveValue('')

  const { ratio, opacity } = await input.evaluate(element => {
    const rgba = (value: string) => {
      const [r = 0, g = 0, b = 0, a = 1] = (value.match(/[\d.]+/g) ?? []).map(
        Number
      )
      return { rgb: [r, g, b], a }
    }
    const mix = (top: number[], under: number[], a: number) =>
      top.map((c, i) => c * a + under[i]! * (1 - a))
    const luminance = (rgb: number[]) =>
      rgb
        .map(c => c / 255)
        .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
        .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
    const placeholder = getComputedStyle(element, '::placeholder')
    const fg = rgba(placeholder.color)
    fg.a *= Number(placeholder.opacity)
    const fills: Array<ReturnType<typeof rgba>> = []
    for (
      let node: Element | null = element;
      node && (fills.at(-1)?.a ?? 0) <= 0.99;
      node = node.parentElement
    ) {
      const fill = rgba(getComputedStyle(node).backgroundColor)
      if (fill.a > 0) fills.push(fill)
    }
    const bg = fills.reduceRight(
      (under, fill) => mix(fill.rgb, under, fill.a),
      [255, 255, 255]
    )
    const [high, low] = [luminance(mix(fg.rgb, bg, fg.a)), luminance(bg)].sort(
      (x, y) => y - x
    )
    return {
      ratio: (high! + 0.05) / (low! + 0.05),
      opacity: Number(placeholder.opacity),
    }
  })

  expect(opacity).toBe(1)
  expect(ratio).toBeGreaterThanOrEqual(4.5)
}

// ---------------------------------------------------------------------------------------------------------------
// Rounded bottom corners of the app bar, at scroll 0

// Largest gap of a channel. The gradient and the image of `/categories` move by 5 at most over the 20 px
// compared; the page background and the white banner are 11 apart, in light and in dark.
const TOLERANCE = 6

type Point = [x: number, y: number]

const readPixels = async (page: Page, points: Point[]) => {
  const { width } = page.viewportSize()!
  const png = await page.screenshot({
    clip: { x: 0, y: 0, width, height: 200 },
    animations: 'disabled',
  })
  // Decoded in a blank page, out of the CSP of the app.
  const decoder = await page.context().newPage()
  const pixels = await decoder.evaluate(
    async ({ base64, points }) => {
      const image = new Image()
      image.src = `data:image/png;base64,${base64}`
      await image.decode()
      const canvas = document.createElement('canvas')
      canvas.width = image.width
      canvas.height = image.height
      const context = canvas.getContext('2d')!
      context.drawImage(image, 0, 0)
      return points.map(([x, y]) => [
        ...context.getImageData(x, y, 1, 1).data.slice(0, 3),
      ])
    },
    { base64: png.toString('base64'), points }
  )
  await decoder.close()
  return pixels
}

const distance = (a: number[], b: number[]) =>
  Math.max(...a.map((channel, i) => Math.abs(channel - b[i]!)))

/**
 * Fails when a corner shows another colour than the surface just under the bar (the grey page background over the
 * gradient of the home page, for instance). Read on pixels: a shadow or a border image painted outside the box is
 * not in the DOM geometry.
 */
const appBarCorners = async ({ page }: Visit) => {
  // The shadow of the bar darkens the surface by a varying amount, the reading progress of a
  // guide draws a line under the bar.
  const style = await page.addStyleTag({
    content: `.main-menu-app-bar { box-shadow: none !important }
            .v-progress-linear { visibility: hidden !important }`,
  })

  try {
    const bar = (await page.locator('.main-menu-app-bar').boundingBox())!
    const bottom = bar.y + bar.height
    // Outside the 40 px radius, and above the content, which starts 8 px higher than the bottom of the bar
    // at 390 px.
    const corner = bottom - 12
    const right = await page.evaluate(
      () => document.documentElement.clientWidth - 3
    )
    const [left, underLeft, rightCorner, underRight] = await readPixels(page, [
      [2, corner],
      [2, bottom + 8],
      [right, corner],
      [right, bottom + 8],
    ])
    expect(distance(left!, underLeft!)).toBeLessThanOrEqual(TOLERANCE)
    expect(distance(rightCorner!, underRight!)).toBeLessThanOrEqual(TOLERANCE)
  } finally {
    // The next checks of this load read the page without it.
    await style.evaluate(element => (element as Element).remove())
  }
}

/** A banner that is not flush with the bar (inside the article card, the docs column, a container) has no shadow. */
const detachedBanner = async ({ page }: Visit) => {
  await expect(page.getByTestId('page-banner')).toHaveCSS('box-shadow', 'none')
}

/**
 * In the order they run on a shared load: the server HTML and the theme, the readings at scroll 0, the checks that
 * scroll, those that change the page (hover, focus, forced state), then the second navigation.
 */

// ---------------------------------------------------------------------------------------------------------------
// Tooltip of the product radar (GOU-4918)

/** The chart starts under the sticky bars, then ends under the bottom of the window. */
const radarTooltip = async ({ page }: Visit) => {
  await scrollThrough(page)
  const chart = page.locator('.impact-radar__chart')
  await expect(chart.locator('canvas')).toBeVisible()
  const { height } = page.viewportSize()!

  for (const top of [60, height - 280]) {
    await chart.evaluate(
      (element, target) =>
        window.scrollBy({
          top: element.getBoundingClientRect().top - target,
          behavior: 'instant',
        }),
      top
    )
    await expect(async () => {
      const box = (await chart.boundingBox())!
      const x = box.x + box.width / 2
      await page.mouse.move(box.x + 2, box.y + 130)
      // Just off the centre of the radar, inside the polygons.
      await page.mouse.move(x + 6, box.y + Math.min(box.width * 0.32, 100) + 22)
      await expect(chart.getByText('Le mieux :')).toBeVisible({ timeout: 1000 })
    }).toPass({ timeout: 10000 })
    const tooltip = chart.getByText('Le mieux :').locator('..')
    for (const axis of await page
      .getByTestId('radar-axes')
      .locator('li')
      .allInnerTexts()) {
      await expect(tooltip).toContainText(axis)
    }
    // Neither cut nor covered: each corner of the tooltip is on screen and on top. It slides to its place.
    await expect
      .poll(
        () =>
          tooltip.evaluate(element => {
            const { left, right, top, bottom } = element.getBoundingClientRect()
            element.style.pointerEvents = 'auto'
            const hidden = [left + 3, right - 3]
              .flatMap(x => [top + 3, bottom - 3].map(y => [x, y] as const))
              .filter(
                ([x, y]) => !element.contains(document.elementFromPoint(x, y))
              )
            element.style.pointerEvents = 'none'
            return hidden
          }),
        { message: `hidden corners, chart at ${top} px` }
      )
      .toEqual([])
  }
}

export const CHECKS = {
  cookieWins: {
    title: 'the cookie wins over the system',
    run: cookieWins,
    readsHtml: true,
  },
  darkSystem: {
    title: 'a dark system without cookie gets a dark page throughout',
    run: darkSystem,
    readsHtml: true,
  },
  lightSystem: {
    title: 'a light system stays light, no cookie stored',
    run: lightSystem,
  },
  headerLogo: {
    title: 'the server HTML carries the header logo, kept at hydration',
    run: headerLogo,
    readsHtml: true,
  },
  lateScopes: {
    title: 'sections hydrated late keep the scoped styles of the page',
    run: lateScopes,
  },
  banner: { title: 'white banner with a rule, texts at AA', run: banner },
  bannerColumn: {
    title: 'banner content on the page column',
    run: bannerColumn,
  },
  categoryHeroColumn: {
    title: 'taxonomy banner and category block on the page column',
    run: categoryHeroColumn,
  },
  listCards: {
    title: 'each list card fits in the page column',
    run: listCards,
  },
  reservedPlaces: {
    title: 'the reserved places sentence is in the server HTML, above the list',
    run: reservedPlaces,
    readsHtml: true,
  },
  notFoundLayout: {
    title: '404 search in the banner, categories under it',
    run: notFoundLayout,
  },
  detachedBanner: {
    title: 'detached banner without shadow',
    run: detachedBanner,
  },
  appBarCorners: {
    title: 'the page runs under the corners of the app bar',
    run: appBarCorners,
  },
  alternatives: {
    title: 'alternatives hydrated on scroll are dark',
    run: alternatives,
  },
  alternativesFit: {
    title: 'alternative cards inside their frame, in full rows',
    run: alternativesFit,
  },
  partnersFit: {
    title: 'partner cards inside their carousel, on every slide',
    run: partnersFit,
  },
  darkSystemHydration: {
    title: 'no light theme left once scrolled, no text under AA',
    run: darkSystemHydration,
  },
  darkA: {
    title: 'no light surface nor text under AA in dark A',
    run: darkA,
  },
  homeCategories: {
    title: 'home categories at AA, at rest and hovered',
    run: homeCategories,
  },
  compareColumns: {
    title: 'the values of the comparator side by side, no word cut',
    run: compareColumns,
  },
  legalText: {
    title: 'legal text without a card, 72 characters a line, at AA',
    run: legalText,
  },
  signIn: {
    title: 'Google button on the column, back to the page, at AA',
    run: signIn,
  },
  notFoundPlaceholder: {
    title: '404 search placeholder at AA',
    run: notFoundPlaceholder,
  },
  errorToast: {
    title: 'client error toast on its state surface',
    run: errorToast,
  },
  nextPageDark: {
    title: 'the next page is rendered dark by the server',
    run: nextPageDark,
  },
  radarTooltip: {
    title: 'the radar tooltip is whole on screen, clear of the bars',
    run: radarTooltip,
  },
  // Last: it leaves the page in the other theme.
  themeButton: {
    title: 'the theme button switches the whole page, for the next ones too',
    run: themeButton,
  },
} satisfies Record<string, Check>

export type CheckName = keyof typeof CHECKS

/**
 * Runs the checks of a load, each in its own step: a failed check does not hide the next ones. The known freeze of
 * Chromium stops the visit and goes up to `replayOnFreeze`, unless a check already failed: a replay would erase it.
 */
export const runChecks = async (checks: Check[], visit: Visit) => {
  const failures: Array<{ title: string; error: Error }> = []
  for (const check of checks) {
    try {
      await test.step(check.title, () => check.run(visit))
    } catch (error) {
      const isFreeze = error instanceof ChromiumFreezeError
      if (isFreeze && !failures.length) throw error
      failures.push({ title: check.title, error: error as Error })
      if (isFreeze) break
    }
  }
  if (failures.length) {
    throw new Error(
      failures
        .map(({ title, error }) => `[${title}]\n${error.stack}`)
        .join('\n\n')
    )
  }
}
