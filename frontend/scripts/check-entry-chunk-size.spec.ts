import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'

import { checkEntryWeight } from './check-entry-chunk-size.mjs'

const outputs: string[] = []

/** Build output with these client chunks; ECharts and the PDF reader have theirs, loaded on demand. */
const buildOutput = (chunks: Record<string, string>) => {
  const output = mkdtempSync(join(tmpdir(), 'entry-weight-'))
  outputs.push(output)
  mkdirSync(join(output, 'server/chunks/virtual'), { recursive: true })
  mkdirSync(join(output, 'public/_nuxt'), { recursive: true })
  writeFileSync(
    join(output, 'server/chunks/virtual/precomputed.mjs'),
    'a={file:"other.js"},b={file:"entry.js",name:"entry",isEntry:true,imports:[]}'
  )
  const files = {
    'echarts.js': 'let k="_echarts_instance_"',
    'pdf.js': 'let k=GlobalWorkerOptions',
    ...chunks,
  }
  for (const [file, content] of Object.entries(files)) {
    writeFileSync(join(output, 'public/_nuxt', file), content)
  }
  return output
}

const fileNames = ({ files }: ReturnType<typeof checkEntryWeight>) =>
  files.map(({ file }: { file: string }) => file)

afterEach(() => {
  for (const output of outputs.splice(0)) {
    rmSync(output, { recursive: true, force: true })
  }
})

describe('check-entry-chunk-size', () => {
  it('weighs the static imports recursively, once each, and leaves the dynamic ones out', () => {
    const result = checkEntryWeight(
      buildOutput({
        'entry.js':
          'import{a as e}from"./shared.js";import"./effect.js";const p=()=>import("./echarts.js")',
        'shared.js': 'export{b}from"./deep.js";export const a=1',
        'deep.js': 'import{a}from"./shared.js";export const b=2',
        'effect.js': 'globalThis.x=1',
      })
    )
    expect(fileNames(result)).toEqual([
      'entry.js',
      'shared.js',
      'effect.js',
      'deep.js',
    ])
    expect(result.errors).toEqual([])
  })

  it('fails when a static import holds ECharts, even within the budget (GOU-5266)', () => {
    const { errors } = checkEntryWeight(
      buildOutput({
        'entry.js': 'import{a}from"./runtime.js"',
        'runtime.js': 'import"./echarts.js"',
      })
    )
    expect(errors).toHaveLength(1)
    expect(errors[0]).toContain('echarts.js holds ECharts')
  })

  it('fails when the total exceeds the budget, whatever the entry weighs alone', () => {
    const noise = Array.from({ length: 4000 }, (_, i) =>
      Math.sin(i).toString(36)
    ).join()
    const output = buildOutput({
      'entry.js': 'import"./shared.js"',
      'shared.js': noise,
    })
    expect(checkEntryWeight(output, 1).errors).toEqual([
      expect.stringContaining('exceed 1 KB gzip'),
    ])
    expect(checkEntryWeight(output, 1000).errors).toEqual([])
  })

  it('fails when no chunk holds a watched library: its marker is out of date', () => {
    const { errors } = checkEntryWeight(
      buildOutput({ 'entry.js': '', 'pdf.js': '' })
    )
    expect(errors).toEqual([expect.stringContaining('No chunk holds the PDF')])
  })
})
