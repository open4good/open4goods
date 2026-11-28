// Gateway page of /contrib/<token>?from=/mcp/<client> links opened from an AI
// assistant without the navigation-signal cookie (served by
// server/utils/contrib-navigation-gateway.ts). Writes the cookie exactly like
// app/plugins/navigation-signal.client.ts (buildNavigationSignalCookie in
// shared/utils/navigation-signal.ts), then reloads the same URL once.
// Static file: the page carries no inline script.
;(() => {
  const COOKIE = 'nudger_nav=1'
  const MAX_AGE_SECONDS = 24 * 60 * 60
  // A reload within this window that lands here again means the cookie is
  // written but not sent back: show the fallback instead of looping.
  const RETRY_WINDOW_MS = 30000
  const target = location.pathname + location.search
  const retryKey = `nudger_contrib_gateway:${target}`

  const showFallback = () => {
    const waiting = document.getElementById('contrib-gateway-waiting')
    const fallback = document.getElementById('contrib-gateway-fallback')
    if (waiting) waiting.hidden = true
    if (fallback) fallback.hidden = false
  }

  let storage
  let retried
  try {
    storage = window.sessionStorage
    const triedAt = Number(storage.getItem(retryKey))
    retried = triedAt > 0 && Date.now() - triedAt < RETRY_WINDOW_MS
    // Cleared so that a manual reload after the fallback tries again.
    storage.removeItem(retryKey)
  } catch {
    // No storage, no loop guard: never reload.
    showFallback()
    return
  }

  if (retried) {
    showFallback()
    return
  }

  document.cookie = [
    COOKIE,
    'Path=/',
    `Max-Age=${MAX_AGE_SECONDS}`,
    'SameSite=Lax',
    ...(location.protocol === 'https:' ? ['Secure'] : []),
  ].join('; ')

  if (!document.cookie.split(';').some(part => part.trim() === COOKIE)) {
    // Cookies disabled.
    showFallback()
    return
  }

  try {
    storage.setItem(retryKey, String(Date.now()))
  } catch {
    showFallback()
    return
  }

  location.replace(target)
})()
