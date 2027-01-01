import type { Page } from '@playwright/test'

/**
 * Visible texts of the page, or of `root`, under the WCAG 2.x AA threshold, and how many were measured: a page left in
 * error would pass with nothing measured. A text on a gradient is measured against each stop, as the beta acceptance
 * script does (GOU-3894); a text on a photo is left out.
 */
export const readContrastFailures = (page: Page, root = 'body') =>
  page.evaluate(selector => {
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
    const result: string[] = []
    let count = 0

    for (const element of document.querySelectorAll(`${selector} *`)) {
      const text = [...element.childNodes]
        .filter(node => node.nodeType === Node.TEXT_NODE)
        .map(node => node.textContent?.trim())
        .join('')
      const style = getComputedStyle(element)
      if (
        !text ||
        element.getClientRects().length === 0 ||
        style.visibility === 'hidden' ||
        opacity(element) <= 0.35 ||
        element.closest(
          'svg, [aria-hidden="true"], :disabled, [aria-disabled="true"]'
        )
      ) {
        continue
      }
      const fg = rgba(style.color)
      fg.a *= opacity(element)

      // Fills above the first gradient, its stops, then the fills under it down to an opaque one.
      const above: Array<ReturnType<typeof rgba>> = []
      const under: Array<ReturnType<typeof rgba>> = []
      let stops: Array<ReturnType<typeof rgba>> | null = null
      let onPhoto = false
      for (
        let node: Element | null = element;
        node;
        node = node.parentElement
      ) {
        const nodeStyle = getComputedStyle(node)
        if (nodeStyle.backgroundImage !== 'none') {
          if (nodeStyle.backgroundImage.includes('url(')) {
            onPhoto = true
            break
          }
          stops ??= (
            nodeStyle.backgroundImage.match(/(rgba?|color)\([^)]+\)/g) ?? []
          ).map(rgba)
        }
        const fill = rgba(nodeStyle.backgroundColor)
        if (fill.a > 0) (stops ? under : above).push(fill)
        if (fill.a >= 0.99) break
      }
      if (onPhoto) continue
      count += 1
      const base = under.reduceRight(
        (below, fill) => mix(fill.rgb, below, fill.a),
        [255, 255, 255]
      )
      const backgrounds = (stops ?? [{ rgb: base, a: 1 }]).map(stop =>
        above.reduceRight(
          (below, fill) => mix(fill.rgb, below, fill.a),
          mix(stop.rgb, base, stop.a)
        )
      )
      const ratio = Math.min(
        ...backgrounds.map(bg => {
          const [high, low] = [
            luminance(mix(fg.rgb, bg, fg.a)),
            luminance(bg),
          ].sort((x, y) => y - x)
          return (high! + 0.05) / (low! + 0.05)
        })
      )
      const size = parseFloat(style.fontSize)
      const large =
        size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
      if (ratio < (large ? 3 : 4.5)) {
        result.push(
          `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 2).join('.')} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
        )
      }
    }
    return { failures: result, measured: count }
  }, root)
