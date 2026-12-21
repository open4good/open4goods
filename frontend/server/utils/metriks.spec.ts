import os from 'node:os'
import path from 'node:path'
import { promises as fs } from 'node:fs'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

describe('metriks server utilities', () => {
  let tempRoot: string
  let weeklyDir: string
  let cwdSpy: ReturnType<typeof vi.spyOn>

  beforeEach(async () => {
    vi.resetModules()
    delete process.env.METRIKS_DATA_DIR
    tempRoot = await fs.mkdtemp(path.join(os.tmpdir(), 'metriks-'))
    weeklyDir = path.join(tempRoot, 'server', 'fixtures', 'metriks', 'weekly')
    await fs.mkdir(weeklyDir, { recursive: true })
    cwdSpy = vi.spyOn(process, 'cwd').mockReturnValue(tempRoot)
  })

  afterEach(async () => {
    cwdSpy?.mockRestore()
    await fs.rm(tempRoot, { recursive: true, force: true })
  })

  it('renders the weekly digest markdown to sanitized html', async () => {
    await fs.writeFile(
      path.join(weeklyDir, 'latest.md'),
      '# Rapport\n\n| Métrique | Valeur |\n| --- | --- |\n| Visiteurs | 277 |\n'
    )

    const { getLatestWeeklyDigest } = await import('~~/server/utils/metriks')
    const digest = await getLatestWeeklyDigest()
    expect(digest?.contentHtml).toContain('<h1>Rapport</h1>')
    expect(digest?.contentHtml).toContain('<table>')
  })

  it('reads the report deployed in METRIKS_DATA_DIR, which has no data snapshots to read anymore', async () => {
    const deployed = path.join(tempRoot, 'metriks-data')
    await fs.mkdir(path.join(deployed, 'weekly'), { recursive: true })
    await fs.writeFile(
      path.join(deployed, 'weekly', 'latest.md'),
      '# Semaine 51\n'
    )
    process.env.METRIKS_DATA_DIR = deployed

    const { getLatestWeeklyDigest } = await import('~~/server/utils/metriks')
    expect((await getLatestWeeklyDigest())?.contentHtml).toContain(
      '<h1>Semaine 51</h1>'
    )
  })

  it('returns null when no weekly digest exists', async () => {
    const { getLatestWeeklyDigest } = await import('~~/server/utils/metriks')
    expect(await getLatestWeeklyDigest()).toBeNull()
  })
})
