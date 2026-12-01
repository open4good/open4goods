/** Pixel comparison of two PNG screenshots with sharp (direct dependency), diff image in red. */
import sharp from 'sharp'

/** Per-channel delta under which two pixels count as equal (anti-aliasing noise). */
const CHANNEL_TOLERANCE = 24

export interface PixelComparison {
  /** Share of differing pixels over the larger of both images. */
  ratio: number
  heights: { off: number; on: number }
}

const raw = (file: string) =>
  sharp(file).ensureAlpha().raw().toBuffer({ resolveWithObject: true })

/** Compares both screenshots top-aligned; writes the diff image when `diffFile` is set. */
export const comparePng = async (
  offFile: string,
  onFile: string,
  diffFile?: string
): Promise<PixelComparison> => {
  const [a, b] = await Promise.all([raw(offFile), raw(onFile)])
  const width = Math.max(a.info.width, b.info.width)
  const height = Math.max(a.info.height, b.info.height)
  const out = Buffer.alloc(width * height * 4)
  let differing = 0
  const px = (img: typeof a, x: number, y: number) =>
    x < img.info.width && y < img.info.height
      ? (y * img.info.width + x) * 4
      : -1
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const i = px(a, x, y)
      const j = px(b, x, y)
      const o = (y * width + x) * 4
      let same = i >= 0 && j >= 0
      for (let c = 0; same && c < 4; c++) {
        same = Math.abs(a.data[i + c]! - b.data[j + c]!) <= CHANNEL_TOLERANCE
      }
      if (same) {
        // Faded copy of the flag-off pixel, so the red differences stand out.
        const grey = (a.data[i]! + a.data[i + 1]! + a.data[i + 2]!) / 3
        out.fill(Math.round(200 + grey / 5), o, o + 3)
      } else {
        differing++
        out[o] = 255
      }
      out[o + 3] = 255
    }
  }
  if (diffFile && differing > 0) {
    await sharp(out, { raw: { width, height, channels: 4 } })
      .png()
      .toFile(diffFile)
  }
  return {
    ratio: differing / (width * height || 1),
    heights: { off: a.info.height, on: b.info.height },
  }
}
