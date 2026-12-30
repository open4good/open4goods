import { mdiArrowRight, mdiClose } from '@mdi/js'
import { describe, expect, it } from 'vitest'
import { rewriteMdiImports } from './mdi-icon-modules'

describe('rewriteMdiImports', () => {
  it('inlines the path of each icon and keeps the line count', () => {
    const code = [
      'import { h } from "vue"',
      'import {',
      '  mdiArrowRight,',
      '  mdiClose as closeIcon,',
      "} from '@mdi/js'",
      'export const icons = [mdiArrowRight, closeIcon]',
    ].join('\n')

    const rewritten = rewriteMdiImports(code)

    expect(rewritten).toBe(
      [
        'import { h } from "vue"',
        `const mdiArrowRight = ${JSON.stringify(mdiArrowRight)}; const closeIcon = ${JSON.stringify(mdiClose)};`,
        '',
        '',
        '',
        'export const icons = [mdiArrowRight, closeIcon]',
      ].join('\n')
    )
  })

  it('leaves code without a named @mdi/js import unchanged', () => {
    expect(rewriteMdiImports('import { h } from "vue"')).toBeNull()
    expect(rewriteMdiImports("import * as mdi from '@mdi/js'")).toBeNull()
  })

  it('fails on a name @mdi/js does not export', () => {
    expect(() =>
      rewriteMdiImports("import { mdiNoSuchIcon } from '@mdi/js'")
    ).toThrow('Unknown @mdi/js import: mdiNoSuchIcon')
  })
})
