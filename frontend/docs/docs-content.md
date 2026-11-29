# Documentation Markdown (Nuxt Content)

This repository serves documentation from **/docs** at the repo root via
`@nuxt/content` (Option A). The module indexes locale folders directly.

## Structure

```
/docs
  /en
    /impact-score
      overview.md
      methodology.md
  /fr
    /impact-score
      overview.md
      methodology.md
```

## Frontmatter contract

Each markdown file can define:

```yaml
---
title: 'Human title'
description: 'Short SEO summary'
tags: ['tag1', 'tag2']
type: 'guide'
icon: 'mdi-book-open-page-variant'
weight: 10
updatedAt: '2026-02-10'
draft: false
published: true
navigation: true
---
```

## Add a new doc

1. Create the markdown file under `/docs/<locale>/...`.
2. Add frontmatter (title + description recommended).
3. Add the language tag (`language:en` or `language:fr`) so rendering is
   restricted to matching domain language.
4. The page becomes available at `/docs/<slug>`.

## Components

### Full page renderer

```vue
<DocsPageRenderer slug-or-path="impact-score/overview" />
```

### Inline renderer

```vue
<DocsInlineRenderer slug-or-path="impact-score/methodology" />
```

### Doc browser (tree + reader)

```vue
<DocBrowser base-path="/docs" />
```

### Cards browser

```vue
<DocCardsBrowser base-path="/docs" />
```

### Search endpoint

The docs browser components call:

```
GET /api/docs/search?locale=en&basePath=/docs/en&query=impact
```

Results are built from the in-memory MiniSearch index on the server.

### Content endpoint

The browser has no content database. A page loads a document with
`useDocsContent().getDocByPath` inside `useAsyncData`:

- on the server, `getDocByPath` queries the `docs` collection, and the page
  passes the document to the browser in its payload, so hydration fetches
  nothing;
- on an in-app navigation, `getDocByPath` runs in the browser and calls:

```
GET /api/docs/content?path=/guides/tv/<slug>
```

The endpoint serves `/docs/...` and `/guides/...` paths only, never a
`published: false` document, and a `draft: true` one only on the dev server.

Do not `await getDocByPath(...)` directly in a page setup: without
`useAsyncData` the call runs again at hydration. A guide page rendered by the
server then fetches its document a second time; before this endpoint existed it
turned into a 404 in the browser.
