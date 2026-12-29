import { appendFileSync } from 'node:fs'
import type { Reporter, TestCase, TestResult } from '@playwright/test/reporter'

/** Annotation of a test replayed after the known freeze; its description is a `FreezeRecord` in JSON. */
export const FREEZE_ANNOTATION = 'chromium-freeze'

export interface FreezeRecord {
  /** Path of the frozen page. */
  page: string
  width: number | undefined
  /** Vuetify theme on screen when the scroll started. */
  theme: string
  /** CPU time of the renderer over the sample, in seconds. */
  cpu: number
}

const cell = (value: unknown) => String(value).replaceAll('|', '\\|')

/**
 * Lists the replayed freezes in the step summary of the CI, green run included (GOU-5582). The tests run in 4 workers:
 * they leave an annotation, and this reporter, alone in the main process, writes the table once. Nothing without freeze.
 */
export default class ChromiumFreezeReporter implements Reporter {
  private readonly rows: string[] = []

  constructor(
    private readonly options: { summaryPath?: string } = {
      summaryPath: process.env.GITHUB_STEP_SUMMARY,
    }
  ) {}

  onTestEnd(test: TestCase, result: TestResult) {
    for (const { type, description } of result.annotations) {
      if (type !== FREEZE_ANNOTATION) continue
      const { page, width, theme, cpu } = JSON.parse(
        description!
      ) as FreezeRecord
      // Project and file names first: ['', 'chromium', 'page-matrix.spec.ts', ...titles].
      const title = test.titlePath().slice(2).join(' › ')
      this.rows.push(
        `| ${[title, page, `${width} px`, theme, `${cpu.toFixed(2)} s`, result.status].map(cell).join(' | ')} |`
      )
    }
  }

  onEnd() {
    if (!this.rows.length) return
    const table = [
      `### Chromium freezes replayed: ${this.rows.length} (GOU-4835)`,
      '',
      '| Test | Page | Width | Theme | Renderer CPU (2 s) | Replay |',
      '| --- | --- | --- | --- | --- | --- |',
      ...this.rows,
      '',
    ].join('\n')
    console.log(`\n${table}`)
    if (this.options.summaryPath) {
      appendFileSync(this.options.summaryPath, `${table}\n`)
    }
  }
}
