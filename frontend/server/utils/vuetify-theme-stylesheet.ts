/**
 * Server-rendered copy of Vuetify's theme stylesheet (GOU-4319).
 *
 * Vuetify writes, into every page, the CSS variables of each theme plus a `bg-`, `text-`, `border-` and
 * `on-` class for each of their ~134 colours, in a `<style>` opened at the top of `<body>`: 163 KB on a blog
 * article. Before hydration the page only needs the variables and the classes its HTML carries: the server
 * copy keeps the `:root` and theme blocks, drops the colour classes no element of the page uses, removes the
 * indentation and moves the sheet to the end of `<head>`, after the stylesheets that set the layer order.
 * At hydration the client finds it by its id and writes Vuetify's full sheet into it (unhead,
 * `renderDOMHead`), so components rendered on the client keep every class.
 */

export const VUETIFY_THEME_STYLESHEET_ID = 'vuetify-theme-stylesheet'

const STYLE_TAG_PATTERN = new RegExp(
  `<style id="${VUETIFY_THEME_STYLESHEET_ID}"[^>]*>([\\s\\S]*?)</style>`
)
const CLASS_ATTRIBUTE_PATTERN = /\sclass="([^"]*)"/g
// A rule on one class only (`.bg-primary`, `.on-surface`): the colour classes Vuetify generates.
const SINGLE_CLASS_SELECTOR = /^\.([\w-]+)$/
const THEME_CLASS_PREFIX = 'v-theme--'

type CssNode =
  | { type: 'rule'; selector: string; declarations: string[] }
  | { type: 'block'; prelude: string; children: CssNode[] }

// Vuetify's sheet only holds `@layer` blocks and rules of custom properties and colours: no string, comment
// or brace inside a value, so the braces are the whole structure.
const parseCss = (css: string): CssNode[] => {
  let index = 0

  const parseNodes = (): CssNode[] => {
    const nodes: CssNode[] = []

    while (index < css.length) {
      const open = css.indexOf('{', index)
      const close = css.indexOf('}', index)

      if (close !== -1 && (open === -1 || close < open)) {
        index = close + 1
        return nodes
      }

      if (open === -1) {
        index = css.length
        return nodes
      }

      const prelude = css.slice(index, open).trim()
      index = open + 1

      if (prelude.startsWith('@')) {
        nodes.push({ type: 'block', prelude, children: parseNodes() })
        continue
      }

      const end = css.indexOf('}', index)
      const body = css.slice(index, end === -1 ? css.length : end)
      index = end === -1 ? css.length : end + 1
      nodes.push({
        type: 'rule',
        selector: prelude,
        declarations: body
          .split(';')
          .map(declaration => declaration.trim())
          .filter(Boolean),
      })
    }

    return nodes
  }

  return parseNodes()
}

const isUnusedColourClass = (selector: string, usedClasses: Set<string>) => {
  const className = SINGLE_CLASS_SELECTOR.exec(selector)?.[1]

  return (
    className !== undefined &&
    !className.startsWith(THEME_CLASS_PREFIX) &&
    !usedClasses.has(className)
  )
}

const serialize = (nodes: CssNode[], usedClasses: Set<string>): string =>
  nodes
    .map(node => {
      if (node.type === 'block') {
        return `${node.prelude}{${serialize(node.children, usedClasses)}}`
      }

      if (isUnusedColourClass(node.selector, usedClasses)) {
        return ''
      }

      return `${node.selector}{${node.declarations.join(';')}}`
    })
    .join('')

const collectClassNames = (html: string): Set<string> => {
  const classes = new Set<string>()

  for (const match of html.matchAll(CLASS_ATTRIBUTE_PATTERN)) {
    match[1]
      ?.split(/\s+/)
      .filter(Boolean)
      .forEach(className => classes.add(className))
  }

  return classes
}

/** Vuetify's theme sheet without the colour classes absent from `usedClasses`, minified. */
export const pruneVuetifyThemeCss = (
  css: string,
  usedClasses: Set<string>
): string => serialize(parseCss(css), usedClasses)

type HtmlParts = {
  head: string[]
  bodyPrepend: string[]
  body: string[]
  bodyAppend: string[]
}

/**
 * Rewrites the rendered page in place: the theme sheet leaves `bodyPrepend`, pruned to the classes of the
 * page, and goes to the end of `head`. Without the sheet, the page is left as it is.
 */
export const moveVuetifyThemeStylesheetToHead = (html: HtmlParts): void => {
  const index = html.bodyPrepend.findIndex(part => STYLE_TAG_PATTERN.test(part))

  if (index === -1) {
    return
  }

  const part = html.bodyPrepend[index] ?? ''
  const match = STYLE_TAG_PATTERN.exec(part)

  if (!match) {
    return
  }

  const usedClasses = collectClassNames(
    [
      ...html.bodyPrepend.map(entry => entry.replace(match[0], '')),
      ...html.body,
      ...html.bodyAppend,
    ].join('')
  )
  const css = pruneVuetifyThemeCss(match[1] ?? '', usedClasses)

  html.bodyPrepend[index] = part.replace(match[0], '')
  html.head.push(`<style id="${VUETIFY_THEME_STYLESHEET_ID}">${css}</style>`)
}
