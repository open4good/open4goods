import type { CheckResult } from './checks.ts'

export interface UrlReport {
  url: string
  slug: string
  title: string
  h1: string
  screenshots: string[]
  checks: CheckResult[]
  /** Informative only (e.g. networkidle fallback): never fails the URL. */
  notes?: string[]
  error?: string
}

export const urlPassed = (r: UrlReport): boolean =>
  !r.error && r.checks.every(c => c.pass)

export const slugify = (url: string): string => {
  const u = new URL(url)
  const raw = `${u.hostname}${u.pathname}`.replace(/\/+$/, '')
  return (
    raw
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '')
      .slice(0, 120) || 'page'
  )
}

export const renderMarkdown = (reports: UrlReport[]): string => {
  const lines = ['# Content review', '']
  for (const r of reports) {
    lines.push(`## ${urlPassed(r) ? 'PASS' : 'FAIL'} ${r.url}`, '')
    if (r.error) lines.push(`- ERROR: ${r.error}`)
    for (const n of r.notes ?? []) lines.push(`- note: ${n}`)
    lines.push(
      `- title: ${r.title || '(none)'}`,
      `- h1: ${r.h1 || '(none)'}`,
      ''
    )
    lines.push('| check | result | detail |', '| --- | --- | --- |')
    for (const c of r.checks) {
      const detail = c.detail
        .replace(/\\/g, '\\\\')
        .replace(/\|/g, '\\|')
        .replace(/\n/g, ' ')
      lines.push(`| ${c.name} | ${c.pass ? 'pass' : 'FAIL'} | ${detail} |`)
    }
    if (r.screenshots.length) {
      lines.push('', 'Screenshots:', ...r.screenshots.map(s => `- ${s}`))
    }
    lines.push('')
  }
  return lines.join('\n')
}
