import { promises as fs } from 'node:fs'
import path from 'node:path'
import DOMPurify from 'isomorphic-dompurify'
import MarkdownIt from 'markdown-it'

/**
 * Server-side access to the weekly Metriks report, kept for the « Rapports hebdo » page (GOU-4553, lot 4b).
 * The figures of /metriks are read live from api (`/api/metriks/live`, GOU-4575): the `data/<provider>`
 * snapshots of the weekly run are no longer read here.
 *
 * The report is produced/versioned in open4goods-config and deployed at runtime to the directory pointed to
 * by `runtimeConfig.metriksDataDir` (env `METRIKS_DATA_DIR`, typically `/opt/open4goods/metriks-data`), as
 * `<root>/weekly/latest.md`. During local dev it falls back to `server/fixtures/metriks`, outside `app/public/`:
 * these are internal, non-public metrics (GOU-438) and must never be reachable as static files.
 */
const markdown = new MarkdownIt({ html: true, linkify: true, breaks: true })

const PROJECT_ROOT = path.resolve(process.cwd())

/** Resolve the configured metriks dir, tolerating contexts where useRuntimeConfig is absent (tests). */
const configuredDir = (): string => {
  try {
    const runtimeConfig = (
      globalThis as { useRuntimeConfig?: () => { metriksDataDir?: string } }
    ).useRuntimeConfig
    const value = runtimeConfig?.().metriksDataDir
    if (value) return value
  } catch {
    // useRuntimeConfig unavailable (e.g. unit tests) — fall back to the env var.
  }
  return process.env.METRIKS_DATA_DIR || ''
}

const candidateRoots = (): string[] => {
  const configured = configuredDir()
  const roots: string[] = []
  if (configured) roots.push(configured)
  roots.push(path.join(PROJECT_ROOT, 'server', 'fixtures', 'metriks'))
  return roots
}

let cachedRoot: string | null = null

const resolveRoot = async (): Promise<string> => {
  if (cachedRoot) return cachedRoot
  for (const candidate of candidateRoots()) {
    try {
      // A valid root contains a `weekly` directory.
      const stats = await fs.stat(path.join(candidate, 'weekly'))
      if (stats.isDirectory()) {
        cachedRoot = candidate
        return cachedRoot
      }
    } catch (error: unknown) {
      if ((error as NodeJS.ErrnoException).code !== 'ENOENT') throw error
    }
  }
  return candidateRoots().at(-1) ?? PROJECT_ROOT
}

export interface WeeklyDigest {
  name: string
  contentHtml: string
}

/** Render the latest weekly markdown digest to sanitized HTML. */
export const getLatestWeeklyDigest = async (): Promise<WeeklyDigest | null> => {
  try {
    const file = path.join(await resolveRoot(), 'weekly', 'latest.md')
    const raw = await fs.readFile(file, 'utf-8')
    return {
      name: 'latest',
      contentHtml: DOMPurify.sanitize(markdown.render(raw)),
    }
  } catch (error: unknown) {
    if ((error as NodeJS.ErrnoException).code === 'ENOENT') return null
    console.error('[metriks] failed to read weekly digest', error)
    return null
  }
}
