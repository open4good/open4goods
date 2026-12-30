import { mkdtempSync, readFileSync, existsSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import type { TestCase, TestResult } from '@playwright/test/reporter'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import ChromiumFreezeReporter, {
  FREEZE_ANNOTATION,
} from './chromium-freeze-reporter'

const test = {
  titlePath: () => ['', 'chromium', 'page-matrix.spec.ts', '/tv (dark | 390)'],
} as TestCase
const result = (annotations: TestResult['annotations']) =>
  ({ status: 'passed', annotations }) as TestResult

describe('ChromiumFreezeReporter', () => {
  let summaryPath: string

  beforeEach(() => {
    summaryPath = join(mkdtempSync(join(tmpdir(), 'freeze-')), 'summary.md')
    vi.spyOn(console, 'log').mockImplementation(() => undefined)
  })

  it('lists a replayed freeze in the step summary', () => {
    const reporter = new ChromiumFreezeReporter({ summaryPath })
    const record = { page: '/tv', width: 390, theme: 'dark-v1', cpu: 0.012 }
    reporter.onTestEnd(test, result([]))
    reporter.onTestEnd(
      test,
      result([
        { type: FREEZE_ANNOTATION, description: JSON.stringify(record) },
        { type: 'issue', description: 'GOU-1' },
      ])
    )
    reporter.onEnd()

    const summary = readFileSync(summaryPath, 'utf8')
    expect(summary).toContain('Chromium freezes replayed: 1')
    expect(summary).toContain(
      '| page-matrix.spec.ts › /tv (dark \\| 390) | /tv | 390 px | dark-v1 | 0.01 s | passed |'
    )
    expect(summary).not.toContain('GOU-1 ')
  })

  it('writes nothing without freeze', () => {
    const reporter = new ChromiumFreezeReporter({ summaryPath })
    reporter.onTestEnd(test, result([]))
    reporter.onEnd()
    expect(existsSync(summaryPath)).toBe(false)
  })
})
