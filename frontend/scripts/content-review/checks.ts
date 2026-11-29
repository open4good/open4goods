/** Pure evaluation of the content-review checks (no browser dependency). */

export interface WidgetObservation {
  name: string
  empty: boolean
  text: string
}

export interface PageObservation {
  status: number | null
  title: string
  h1: string
  /** Mobile viewport: documentElement.scrollWidth / window.innerWidth. */
  scrollWidth: number
  /** Informative only: with isMobile the layout viewport grows to the content. */
  innerWidth: number
  /** Reference width: the mobile profile width (page.viewportSize().width). */
  viewportWidth: number
  widestElement: string | null
  widgets: WidgetObservation[]
  errorPageDetected: boolean
  pageErrors: string[]
  consoleErrors: string[]
}

export interface CheckResult {
  name: string
  pass: boolean
  detail: string
}

const HYDRATION_RE = /hydrat/i

/** Titles / headings rendered by app/error.vue (fr-FR) and Nuxt defaults. */
export const ERROR_PAGE_PATTERNS: RegExp[] = [
  /nous ne trouvons pas cette page/i,
  /page introuvable/i,
  /nous corrigeons le probl[èe]me/i,
  /\b404\b.*(not found|introuvable)/i,
  /^page not found$/i,
]

export const looksLikeErrorPage = (...texts: string[]): boolean =>
  texts.some(text => ERROR_PAGE_PATTERNS.some(re => re.test(text.trim())))

export const evaluateChecks = (obs: PageObservation): CheckResult[] => {
  const hydrationWarnings = obs.consoleErrors.filter(m => HYDRATION_RE.test(m))
  const otherConsole = obs.consoleErrors.filter(m => !HYDRATION_RE.test(m))
  const emptyWidgets = obs.widgets.filter(w => w.empty)
  const overflow = obs.scrollWidth > obs.viewportWidth
  const errorPage =
    obs.errorPageDetected || looksLikeErrorPage(obs.title, obs.h1)
  const statusOk = obs.status === 200

  return [
    {
      name: 'http-status',
      pass: statusOk,
      detail: `HTTP ${obs.status ?? 'n/a'}`,
    },
    {
      name: 'error-page-after-hydration',
      pass: !errorPage,
      detail: errorPage
        ? `error page content after hydration (title "${obs.title}", h1 "${obs.h1}")`
        : 'no error page content',
    },
    {
      name: 'mobile-overflow',
      pass: !overflow,
      detail: overflow
        ? `scrollWidth ${obs.scrollWidth} > viewport ${obs.viewportWidth}; widest: ${obs.widestElement ?? 'unknown'}`
        : `scrollWidth ${obs.scrollWidth} <= viewport ${obs.viewportWidth}`,
    },
    {
      name: 'empty-widget',
      pass: emptyWidgets.length === 0,
      detail: emptyWidgets.length
        ? emptyWidgets.map(w => `${w.name}: "${w.text}"`).join('; ')
        : `${obs.widgets.length} widget(s), none empty`,
    },
    {
      name: 'page-errors',
      pass: obs.pageErrors.length === 0,
      detail: obs.pageErrors.length ? obs.pageErrors.join(' | ') : 'none',
    },
    {
      name: 'console-errors',
      pass: otherConsole.length === 0,
      detail: otherConsole.length ? otherConsole.join(' | ') : 'none',
    },
    {
      name: 'hydration-warnings',
      pass: hydrationWarnings.length === 0,
      detail: hydrationWarnings.length ? hydrationWarnings.join(' | ') : 'none',
    },
    {
      name: 'title-h1',
      pass: obs.title.trim().length > 0 && obs.h1.trim().length > 0,
      detail: `title "${obs.title}", h1 "${obs.h1}"`,
    },
  ]
}
