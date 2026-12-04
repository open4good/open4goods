import { readFileSync, readdirSync } from 'node:fs'
import { join, resolve } from 'node:path'

import { describe, expect, it } from 'vitest'
import { parse } from 'yaml'

// `updatedAt` feeds the sitemap `lastmod`, the JSON-LD `dateModified` and the visible "Mis à jour le"
// of every blog article. It moves only on a significant change of the article (rule in
// docs/markdown-mapping.md, "Blog dates"). A tool that rewrites every post must keep it: in January
// 2026, 58 of 76 posts got the same bulk stamp, which made the whole blog `lastmod` meaningless.
const BLOG_DIR = resolve(__dirname, '../../content/blog')

// A real editorial pass can touch several posts the same day (9 on 2026-11-09, GOU-1985).
const MAX_POSTS_UPDATED_THE_SAME_DAY = 15

interface PostDates {
  file: string
  date: string
  updatedAt: string | null
}

const listMarkdown = (dir: string): string[] =>
  readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) return listMarkdown(path)
    return entry.name.endsWith('.md') ? [path] : []
  })

const readDates = (path: string): PostDates => {
  const frontmatter = /^---\n([\s\S]*?)\n---\n/.exec(
    readFileSync(path, 'utf8')
  )?.[1]
  const data = (frontmatter ? parse(frontmatter) : {}) as Record<
    string,
    unknown
  >
  return {
    file: path.slice(BLOG_DIR.length + 1),
    date: String(data.date),
    updatedAt: data.updatedAt == null ? null : String(data.updatedAt),
  }
}

const posts = listMarkdown(BLOG_DIR).map(readDates)
// Posts never modified after publication carry `updatedAt` equal to `date`.
const updated = posts.filter(
  (post): post is PostDates & { updatedAt: string } =>
    post.updatedAt !== null && post.updatedAt !== post.date
)

describe('content/blog updatedAt', () => {
  it('reads the posts', () => {
    expect(posts.length).toBeGreaterThan(0)
  })

  it('is never before the publication date', () => {
    const before = updated
      .filter(post => Date.parse(post.updatedAt) < Date.parse(post.date))
      .map(post => `${post.file}: ${post.updatedAt} < ${post.date}`)
    expect(before).toEqual([])
  })

  it(`is shared by at most ${MAX_POSTS_UPDATED_THE_SAME_DAY} posts on one day`, () => {
    const byDay = new Map<string, string[]>()
    for (const post of updated) {
      const day = post.updatedAt.slice(0, 10)
      byDay.set(day, [...(byDay.get(day) ?? []), post.file])
    }
    const bulk = [...byDay]
      .filter(([, files]) => files.length > MAX_POSTS_UPDATED_THE_SAME_DAY)
      .map(([day, files]) => `${day}: ${files.length} posts`)
    expect(bulk).toEqual([])
  })
})
