import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'

import { checkStableEntryImport } from './check-stable-entry-import.mjs'

const outputs: string[] = []

const STABLE_ENTRY = 'var a=1,b=2;export{a as computed,b as useRoute}'
const STABLE_PAGE = 'import{computed as e}from"#entry";export default e'

/** Build output with this renderer line and these client chunks; the entry is `entry.js`. */
const buildOutput = (renderer: string, chunks: Record<string, string>) => {
  const output = mkdtempSync(join(tmpdir(), 'stable-entry-'))
  outputs.push(output)
  mkdirSync(join(output, 'server/chunks/virtual'), { recursive: true })
  mkdirSync(join(output, 'server/chunks/routes'), { recursive: true })
  mkdirSync(join(output, 'public/_nuxt'), { recursive: true })
  writeFileSync(
    join(output, 'server/chunks/virtual/precomputed.mjs'),
    'a={file:"page.js"},b={file:"entry.js",name:"entry",isEntry:true,imports:[]}'
  )
  writeFileSync(join(output, 'server/chunks/routes/renderer.mjs'), renderer)
  for (const [file, content] of Object.entries(chunks)) {
    writeFileSync(join(output, 'public/_nuxt', file), content)
  }
  return output
}

afterEach(() => {
  for (const output of outputs.splice(0)) {
    rmSync(output, { recursive: true, force: true })
  }
})

describe('check-stable-entry-import', () => {
  it('passes when the server maps #entry and the chunks import it so', () => {
    const result = checkStableEntryImport(
      buildOutput('const entryFileName = "entry.js";', {
        'entry.js': STABLE_ENTRY,
        'page.js': STABLE_PAGE,
      })
    )
    expect(result.errors).toEqual([])
    expect(result.importers).toBe(1)
  })

  it('fails when Nuxt dropped the import map (GOU-5641)', () => {
    const { errors } = checkStableEntryImport(
      buildOutput('const entryFileName = void 0;', {
        'entry.js': STABLE_ENTRY,
        'page.js': 'import{computed as e}from"./entry.js";export default e',
      })
    )
    expect(errors).toEqual([
      expect.stringContaining('renders no import map'),
      expect.stringContaining('1 chunks import the entry by its file name'),
      'No chunk imports #entry',
    ])
  })

  it('fails when a chunk loads the entry by its name, even dynamically', () => {
    const { errors } = checkStableEntryImport(
      buildOutput('const entryFileName = "entry.js";', {
        'entry.js': STABLE_ENTRY,
        'page.js': STABLE_PAGE,
        'lazy.js': 'const m=()=>import("./entry.js")',
      })
    )
    expect(errors).toEqual([
      expect.stringContaining(
        '1 chunks import the entry by its file name (lazy.js'
      ),
    ])
  })
})
