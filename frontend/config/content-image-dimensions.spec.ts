// @vitest-environment node
import { mkdirSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

import sharp from 'sharp'
import { afterAll, beforeAll, describe, expect, it } from 'vitest'

import { addImageDimensions, imageSitePath } from './content-image-dimensions'

let publicDir: string

beforeAll(async () => {
  publicDir = mkdtempSync(join(tmpdir(), 'content-images-'))
  mkdirSync(join(publicDir, 'images/blog/four'), { recursive: true })
  await sharp({
    create: { width: 640, height: 480, channels: 3, background: '#ffffff' },
  })
    .jpeg()
    .toFile(join(publicDir, 'images/blog/four/four.jpg'))
})

afterAll(() => rmSync(publicDir, { recursive: true, force: true }))

describe('content image dimensions (GOU-3379)', () => {
  it('resolves blog filenames under /images/blog/{slug}/, keeps rooted paths', () => {
    expect(imageSitePath('four.jpg', 'four')).toBe('/images/blog/four/four.jpg')
    expect(imageSitePath('/images/a.png?v=2', 'four')).toBe('/images/a.png')
    expect(imageSitePath('four.jpg')).toBeNull()
    expect(imageSitePath('https://cdn.example/a.png', 'four')).toBeNull()
    expect(imageSitePath('//cdn.example/a.png', 'four')).toBeNull()
  })

  it('writes the file size on images and figures of the parsed body', async () => {
    const body: unknown[] = [
      ['p', {}, ['img', { src: 'four.jpg', alt: 'Four' }]],
      ['figure', { src: '/images/blog/four/four.jpg', alt: 'Four' }],
      ['p', {}, ['img', { src: 'absent.jpg', alt: '' }]],
      ['p', {}, ['img', { src: 'https://cdn.example/a.png', alt: '' }]],
      ['p', {}, ['img', { src: 'four.jpg', alt: '', width: 320 }]],
    ]

    await addImageDimensions(body, 'four', [publicDir])

    expect(body).toEqual([
      [
        'p',
        {},
        ['img', { src: 'four.jpg', alt: 'Four', width: 640, height: 480 }],
      ],
      [
        'figure',
        {
          src: '/images/blog/four/four.jpg',
          alt: 'Four',
          width: 640,
          height: 480,
        },
      ],
      ['p', {}, ['img', { src: 'absent.jpg', alt: '' }]],
      ['p', {}, ['img', { src: 'https://cdn.example/a.png', alt: '' }]],
      ['p', {}, ['img', { src: 'four.jpg', alt: '', width: 320 }]],
    ])
  })
})
