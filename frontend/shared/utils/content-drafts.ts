/**
 * Whether the content drafts runtime flag is on: `blogShowDrafts`, set by
 * NUXT_BLOG_SHOW_DRAFTS=true on beta only. It covers both the blog and the guides: a `draft: true`
 * post or guide is then served at its URL for review (banner, noindex, never cached), and stays
 * out of every listing. Runtime config read from the environment may hold the string `'true'`.
 */
export const isContentDraftsFlagEnabled = (value: unknown): boolean =>
  value === true || value === 'true'
