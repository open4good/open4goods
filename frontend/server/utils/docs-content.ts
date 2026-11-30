import type { H3Event } from 'h3'
import { queryCollection } from '@nuxt/content/server'

import {
  isAllowedPath,
  normalizeBasePath,
  selectDocsForLocale,
  toDocsSearchSection,
  type DocsDoc,
  type DocsLocale,
  type DocsSearchSection,
} from '~~/shared/utils/docs-collection'

/** Collection paths are `/docs/...` or `/guides/...`, made of plain slug segments. */
const DOC_PATH_PATTERN = /^(?:\/[A-Za-z0-9][A-Za-z0-9._-]*)+$/u

/**
 * Validates the `path` query parameter of GET /api/docs/content: a string naming a document of
 * the `docs` collection (`/docs/...` or `/guides/...`). Anything else (array, traversal, another
 * collection) gives null.
 */
export function normalizeDocsContentPath(raw: unknown): string | null {
  if (typeof raw !== 'string') {
    return null
  }
  const path = raw.trim()
  if (!DOC_PATH_PATTERN.test(path) || path.includes('..')) {
    return null
  }
  return isAllowedPath(path) ? path : null
}

export type FindDocsContentOptions = {
  /**
   * Also return a `draft: true` document, so that it can be reviewed at its URL. The route sets it
   * on the dev server and from the `blogShowDrafts` runtime config (NUXT_BLOG_SHOW_DRAFTS=true on
   * beta), the flag shared with the blog drafts.
   */
  includeDrafts?: boolean
}

/**
 * The document of the `docs` collection at `path`, or null. A `published: false` document is never
 * served, and a `draft: true` one only with `includeDrafts`: the same rule as `getDocByPath` in
 * useDocsContent, applied here so that the route cannot leak what the pages hide. The locale rule
 * stays with the caller, which knows the locale it renders.
 */
export async function findDocsContentByPath(
  event: H3Event,
  path: string,
  { includeDrafts = false }: FindDocsContentOptions = {}
): Promise<DocsDoc | null> {
  const doc = (await queryCollection(event, 'docs')
    .where('path', '=', path)
    .first()) as DocsDoc | null

  if (!doc || doc.published === false) {
    return null
  }
  if (doc.draft && !includeDrafts) {
    return null
  }
  return doc
}

/**
 * The search entries of the docs of one locale under `basePath` (`/docs/<locale>/...`), with the
 * listing rule of `useDocsContent().listDocs`: published, visible for the locale, drafts on the dev
 * server only. Queried with the request event: in Nitro, `queryCollection` needs it.
 */
export async function listDocsSearchSections(
  event: H3Event,
  { locale, basePath }: { locale: DocsLocale; basePath?: string | null }
): Promise<DocsSearchSection[]> {
  const prefix = `${normalizeBasePath(basePath)}/${locale}/`
  const docs = (await queryCollection(event, 'docs')
    .where('path', 'LIKE', `${prefix}%`)
    .all()) as DocsDoc[]

  return selectDocsForLocale(docs, locale).map(toDocsSearchSection)
}
