/**
 * Guards against open redirects: only same-origin, root-relative paths are
 * accepted (rejects absolute URLs and protocol-relative `//host` targets).
 * Browsers read `\` as `/` and drop tabs and line breaks from a Location, so
 * `/\evil.example` or `/<tab>/evil.example` would also leave the site.
 */
// eslint-disable-next-line no-control-regex
const UNSAFE_REDIRECT_CHARACTERS = /[\\\u0000-\u001f\u007f]/u

export const isSafeRedirectTarget = (target: unknown): target is string =>
  typeof target === 'string' &&
  target.startsWith('/') &&
  !target.startsWith('//') &&
  !UNSAFE_REDIRECT_CHARACTERS.test(target)
