export interface BlogTocEntry {
  id: string
  label: string
}

/** Minimum number of H2 for an article to get a table of contents (GOU-3075). */
export const BLOG_TOC_MIN_HEADINGS = 3
