import { describe, expect, it } from 'vitest'

import { inlineStylesheets } from './inline-stylesheets'

const CORE =
  '<link rel="stylesheet" href="/_nuxt/styles-core.CG29Llsf.css" crossorigin>'
const READING =
  '<link rel="stylesheet" href="/_nuxt/styles-reading.C216z6nu.css" crossorigin>'
const READING_CSS = '@layer a{.docs-prose{color:red}}.x[data-v-1]{margin:0}'

describe('inline-stylesheets', () => {
  it('writes the sheet at the place of its link and keeps the other links', () => {
    const html = {
      head: [
        `<title>Article</title>${CORE}${READING}<link rel="preload" as="font" href="/f.woff2">`,
        '<style id="vuetify-theme-stylesheet">:root{}</style>',
      ],
    }

    inlineStylesheets(
      html,
      new Map([['styles-reading.C216z6nu.css', READING_CSS]])
    )

    expect(html.head).toEqual([
      `<title>Article</title>${CORE}<style data-inline-sheet="styles-reading.C216z6nu.css">${READING_CSS}</style><link rel="preload" as="font" href="/f.woff2">`,
      '<style id="vuetify-theme-stylesheet">:root{}</style>',
    ])
  })

  it('leaves a page that does not link the sheet as it is', () => {
    const html = { head: [CORE] }

    inlineStylesheets(
      html,
      new Map([['styles-reading.C216z6nu.css', READING_CSS]])
    )

    expect(html.head).toEqual([CORE])
  })

  it('keeps the link of a sheet that could close the style element, or of another build', () => {
    const html = { head: [READING] }

    inlineStylesheets(
      html,
      new Map([
        ['styles-reading.C216z6nu.css', '.a::after{content:"</style>"}'],
        ['styles-reading.Other123.css', READING_CSS],
      ])
    )

    expect(html.head).toEqual([READING])
  })

  it('keeps `$` sequences of the CSS as they are', () => {
    const html = { head: [READING] }
    const css = '.a::after{content:"$&$1"}'

    inlineStylesheets(html, new Map([['styles-reading.C216z6nu.css', css]]))

    expect(html.head[0]).toBe(
      `<style data-inline-sheet="styles-reading.C216z6nu.css">${css}</style>`
    )
  })
})
