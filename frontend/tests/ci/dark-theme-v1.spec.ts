import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { expect, test, type Page } from '@playwright/test'

/**
 * Dark A complete (docs/design/mode-sombre.md, choices 2 and 4, GOU-3893), on the default CI build
 * and a dark theme cookie. Fails when a page of the scope keeps a light
 * surface (relative luminance over 0.25) or a visible text under the WCAG 2.x AA threshold, at 390 and 1440 px.
 * Light surfaces kept on purpose: the action colour (couleurs.md rule 2), the white frame of product photos
 * (mockup `carte-produit.html`), energy classes, note pastilles and score bars, the active chip on the gradient
 * (couleurs.md § 4.2) and loaders.
 */
// The default CI server renders the DA v1 (GOU-4203).
const DESIGN_V1_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const PAGES = [
  '/',
  '/televiseurs',
  '/televiseurs/televiseur-32-pouces',
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024',
  '/rechercher?q=tv',
  '/comparer#8718863041000',
  '/impact-score',
  '/blog/classe-energetique-a-a-g-etiquette-ou-impact-score',
]
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
const KEPT_LIGHT = [
  '.product-card__media-wrapper',
  '.product-gallery-wrapper',
  '.energy-class-arrow',
  '.impact-score-note__dot',
  '.impact-score-panel__fill',
  '.page-banner__chip',
  '.v-progress-linear',
].join(', ')

const darkA = (
  JSON.parse(
    readFileSync(
      resolve(process.cwd(), '../docs/design/outils/couleurs-roles.json'),
      'utf8'
    )
  ) as { themes: Record<string, Record<string, string>> }
).themes['sombre-a']!
const ACTION_FILLS = [darkA['action.bg']!, darkA['action.bg-hover']!]

test.use({ baseURL: DESIGN_V1_URL })

// Lazy sections and reveal animations render once scrolled into view.
const scrollThrough = async (page: Page) => {
  await page.evaluate(async () => {
    for (let y = 0; y < document.documentElement.scrollHeight; y += 600) {
      window.scrollTo(0, y)
      await new Promise(done => setTimeout(done, 80))
    }
    window.scrollTo(0, 0)
  })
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

for (const viewport of VIEWPORTS) {
  for (const path of PAGES) {
    test(`${path} has no light surface nor text under AA in dark A (${viewport.width} px)`, async ({
      page,
      context,
    }) => {
      await context.addCookies([
        {
          name: 'open4goods-preferred-theme',
          value: 'dark',
          url: DESIGN_V1_URL,
        },
      ])
      await page.setViewportSize(viewport)
      await page.goto(path, { waitUntil: 'networkidle' })
      await expect(page.locator('.v-application')).toHaveClass(
        /v-theme--dark-v1/
      )
      await scrollThrough(page)
      await expectDarkA(page)
    })
  }

  // Dark system, no cookie (GOU-4086): the server renders the light theme and the client switches once
  // hydrated. A section hydrated on scroll (`hydrateOnVisible`) hydrates afterwards, and Vue does not patch
  // classes at hydration: it kept the light theme class of the server HTML, like the icons of the published
  // editorial block of `/televiseurs` (`CategoryHubEditorial`, hydrated on scroll, GOU-4605). The filtered
  // listing covers the lazily hydrated filters sidebar (GOU-4088).
  for (const path of [
    '/televiseurs',
    '/televiseurs/televiseur-32-pouces',
    '/televiseurs/8718863041000-television-philips-40pfs600912-2024',
  ]) {
    test(`${path} switched from a dark system keeps no light theme (${viewport.width} px)`, async ({
      page,
    }) => {
      await page.setViewportSize(viewport)
      await page.emulateMedia({ colorScheme: 'dark' })
      await page.goto(path, { waitUntil: 'networkidle' })
      await expect(page.locator('.v-application')).toHaveClass(
        /v-theme--dark-v1/
      )
      await scrollThrough(page)

      if (path === '/televiseurs') {
        const hubIcons = page.locator('.category-hub__link .v-icon')
        await expect(hubIcons.first()).toBeAttached()
        for (const icon of await hubIcons.all()) {
          await expect(icon).toHaveClass(/v-theme--dark-v1/)
        }
      }
      const lightThemed = await page.evaluate(() =>
        [...document.querySelectorAll('.v-theme--nudger-v1')].map(
          element =>
            `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 3).join('.')}`
        )
      )
      expect(lightThemed).toEqual([])
      await expectDarkA(page)
    })
  }
}

// GOU-4137: the offline-ready snackbar shows once the service worker has cached the app, too late or too early
// for the page checks above depending on the run. It is forced here, through the state the service worker sets
// (`useState('pwa-offline-ready')`), and must keep the state surface of couleurs.md: no light surface in dark A.
// GOU-4139: the client error toast of `app.vue` (`useState('client-error-toast')`) shows only on an error; it is
// forced the same way and takes the error state surface.
const STATE_SNACKBARS = [
  {
    name: 'offline-ready snackbar',
    selector: '[data-test="pwa-offline-ready"] .v-snackbar__wrapper',
    stateKey: '$spwa-offline-ready',
    value: true,
    state: 'success',
  },
  {
    name: 'client error toast',
    selector: '[data-test="client-error-toast"] .v-snackbar__wrapper',
    stateKey: '$sclient-error-toast',
    value: 'Erreur de test (GOU-4139)',
    state: 'error',
  },
] as const

for (const snackbarCase of STATE_SNACKBARS) {
  for (const [cookie, theme, da] of [
    ['dark', 'dark-v1', 'sombre-a'],
    ['light', 'nudger-v1', 'clair'],
  ] as const) {
    test(`the ${snackbarCase.name} is a ${da} state surface`, async ({
      page,
      context,
    }) => {
      await context.addCookies([
        {
          name: 'open4goods-preferred-theme',
          value: cookie,
          url: DESIGN_V1_URL,
        },
      ])
      await page.goto('/', { waitUntil: 'networkidle' })
      await expect(page.locator('.v-application')).toHaveClass(
        new RegExp(`v-theme--${theme}`)
      )
      await page.waitForFunction(() => {
        const root = document.querySelector('#__nuxt') as
          | (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } })
          | null
        return root?.__vue_app__?.$nuxt?.isHydrating === false
      })
      await page.evaluate(({ stateKey: key, value }) => {
        const root = document.querySelector('#__nuxt') as Element & {
          __vue_app__: {
            $nuxt: { payload: { state: Record<string, unknown> } }
          }
        }
        root.__vue_app__.$nuxt.payload.state[key] = value
      }, snackbarCase)

      const snackbar = page.locator(snackbarCase.selector)
      await expect(snackbar).toBeVisible()
      const roles = (
        JSON.parse(
          readFileSync(
            resolve(process.cwd(), '../docs/design/outils/couleurs-roles.json'),
            'utf8'
          )
        ) as { themes: Record<string, Record<string, string>> }
      ).themes[da]!
      const rgb = (hex: string) =>
        `rgb(${[1, 3, 5].map(i => Number.parseInt(hex.slice(i, i + 2), 16)).join(', ')})`
      await expect(snackbar).toHaveCSS(
        'background-color',
        rgb(roles[`state.${snackbarCase.state}.bg`]!)
      )
      await expect(snackbar).toHaveCSS(
        'color',
        rgb(roles[`state.${snackbarCase.state}.text`]!)
      )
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
      if (theme === 'dark-v1') {
        await expectDarkA(page)
      }
    })
  }
}
