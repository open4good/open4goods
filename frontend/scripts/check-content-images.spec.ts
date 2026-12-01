// @vitest-environment node
import { mkdirSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

import sharp from 'sharp'
import { afterAll, beforeAll, describe, expect, it } from 'vitest'

import { checkFile } from './check-content-images.mjs'

const article = (...body: string[]) =>
  ['---', 'title: "Test"', '---', '', ...body].join('\n')

const barChart = (...yaml: string[]) => [
  '::bar-chart',
  '---',
  ...yaml,
  '---',
  '::',
]

let publicDir: string

const blank = (width: number) =>
  sharp({
    create: { width, height: 400, channels: 3, background: '#ffffff' },
  })

beforeAll(async () => {
  publicDir = mkdtempSync(join(tmpdir(), 'content-images-'))
  mkdirSync(join(publicDir, 'images/blog/four'), { recursive: true })
  await blank(1200).png().toFile(join(publicDir, 'images/blog/four/ok.png'))
  await blank(1300).png().toFile(join(publicDir, 'images/blog/four/wide.png'))
  // Uncompressed noise: far over MAX_BYTES.
  const pixels = Buffer.alloc(800 * 800 * 3)
  for (let i = 0; i < pixels.length; i++) pixels[i] = (i * 7919) % 251
  await sharp(pixels, { raw: { width: 800, height: 800, channels: 3 } })
    .png({ compressionLevel: 0 })
    .toFile(join(publicDir, 'images/blog/four/heavy.png'))
})

afterAll(() => rmSync(publicDir, { recursive: true, force: true }))

const check = (...body: string[]) =>
  checkFile(article(...body), 'a.md', 'four', [publicDir]).then(errors =>
    errors.map(error => error.replace(/: \S+$/, ''))
  )

describe('check-content-images (GOU-3379)', () => {
  it('accepts described or decorative images, figures and complete bar charts', async () => {
    expect(
      await check(
        '![Un four](ok.png) et ![](/images/blog/four/ok.png){decorative}',
        '',
        '::figure{src="ok.png" alt="Un four" caption="Four de 71 L" credit="Nudger"}',
        '::',
        '',
        ...barChart(
          'source: Catalogue Nudger',
          "date: '2026-11-30'",
          'data:',
          '  - label: 70 à 80 L',
          '    value: 59'
        ),
        '',
        '```md',
        '![](absent.png)',
        '```'
      )
    ).toEqual([])
  })

  it('refuses missing alt, external, missing, wide or heavy images and incomplete charts', async () => {
    expect(
      await check(
        '![](ok.png)',
        '![ ](ok.png "Titre")',
        '::figure{src="ok.png" caption="Sans alt"}',
        '::figure{alt="Sans src"}',
        '![Distante](https://example.com/a.png)',
        '![Absente](absent.png)',
        '![Large](wide.png)',
        '![Lourde](heavy.png)',
        ...barChart(
          'data:',
          '  - label: Sans valeur',
          '  - label: Négative',
          '    value: -3'
        ),
        '::bar-chart{source="S" date="2026-11-30" :data=\'[{"label":"A","value":1}]\'}',
        '::'
      )
    ).toEqual([
      'a.md:5 image without alt (write one, or mark it {decorative})',
      'a.md:6 image without alt (write one, or mark it {decorative})',
      'a.md:7 image without alt (write one, or mark it {decorative})',
      'a.md:8 figure without src',
      'a.md:13 bar-chart without a valid entry (label and value 0 or more)',
      'a.md:13 bar-chart without source',
      'a.md:13 bar-chart without date',
      'a.md:9 external image (size unknown at build time)',
      'a.md:10 image not found in public/ nor app/public/: /images/blog/four/absent.png',
      'a.md:11 image wider than 1200 px (1300 px)',
      expect.stringMatching(/^a\.md:12 image over 300 KB \(\d+ KB\)$/),
    ])
  })
})
