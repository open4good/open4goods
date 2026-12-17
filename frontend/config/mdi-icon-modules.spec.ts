import { mdiClose } from '@mdi/js'
import { describe, expect, it } from 'vitest'
import { mdiIconModulesPlugin, rewriteMdiImports } from './mdi-icon-modules'

describe('rewriteMdiImports', () => {
  it('imports each icon from its own module and keeps the line count', () => {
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
        "import mdiArrowRight from 'virtual:nudger-mdi/mdiArrowRight'; import closeIcon from 'virtual:nudger-mdi/mdiClose';",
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

describe('mdiIconModulesPlugin', () => {
  it('loads the path of the icon of a virtual module', () => {
    const id = mdiIconModulesPlugin.resolveId('virtual:nudger-mdi/mdiClose')

    expect(id).toBe('\0virtual:nudger-mdi/mdiClose')
    expect(mdiIconModulesPlugin.load(id!)).toBe(
      `export default ${JSON.stringify(mdiClose)}`
    )
    expect(mdiIconModulesPlugin.resolveId('@mdi/js')).toBeNull()
  })
})
