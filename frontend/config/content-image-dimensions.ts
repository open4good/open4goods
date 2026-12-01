import { existsSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

import sharp from 'sharp'

/**
 * Width and height of the local images of the blog articles and the buying guides, written into
 * their parsed body at build time (GOU-3379) by the `content:file:afterParse` hook of
 * nuxt.config.ts. <ContentProseImg> and <ContentFigure> render them as `width`/`height`
 * attributes: the browser reserves the space before the image loads (no layout shift).
 *
 * Kept free of Nuxt imports: scripts/check-content-images.mjs runs it with plain Node.
 */
export interface ImageSize {
  width: number
  height: number
}

/** `public/` and `app/public/`, both merged into `.output/public`, which IPX reads in production. */
export const PUBLIC_DIRS = ['../public', '../app/public'].map(dir =>
  fileURLToPath(new URL(dir, import.meta.url))
)

/** Markdown images (`img`) and `::figure` blocks carry a `src`. */
const IMAGE_TAGS = new Set(['img', 'figure'])

/** `https://…`, `//host/…`, `data:…`: not a file of the site. */
export const isExternalSrc = (src: string): boolean =>
  src.startsWith('//') || /^[a-z][a-z0-9+.-]*:/i.test(src)

/**
 * Site path of an image `src`: rooted paths as written, a bare filename of a blog article under
 * `/images/blog/{slug}/` (same rule as `resolveRelativeSrc` in server/utils/blog-content.ts).
 * Null for an external src, a fragment, or a relative src outside the blog.
 */
export function imageSitePath(src: string, slug?: string): string | null {
  const path = src.trim().split(/[?#]/)[0] ?? ''
  if (!path || isExternalSrc(path)) {
    return null
  }
  if (path.startsWith('/')) {
    return path
  }
  return slug ? `/images/blog/${slug}/${path}` : null
}

/** File of a site path in the first public directory that holds it, or null. */
export function findPublicFile(
  sitePath: string,
  publicDirs: string[] = PUBLIC_DIRS
): string | null {
  let decoded = sitePath
  try {
    decoded = decodeURI(sitePath)
  } catch {
    // Malformed escape: look the path up as written.
  }
  return (
    publicDirs.map(dir => join(dir, decoded)).find(file => existsSync(file)) ??
    null
  )
}

const sizes = new Map<string, Promise<ImageSize | null>>()

/** Displayed size of an image file (EXIF orientation applied), null when sharp cannot read it. */
export function readImageSize(file: string): Promise<ImageSize | null> {
  let size = sizes.get(file)
  if (!size) {
    size = sharp(file)
      .metadata()
      .then(({ width, height, autoOrient }) => {
        const oriented = autoOrient ?? { width, height }
        return oriented.width && oriented.height
          ? { width: oriented.width, height: oriented.height }
          : null
      })
      .catch(() => null)
    sizes.set(file, size)
  }
  return size
}

type MinimarkNode = string | [string, Record<string, unknown>, ...unknown[]]

/**
 * Sets `width` and `height` on every `img` and `figure` node of a minimark body whose `src` is a
 * local file, unless the author set one of them. An external or missing image is left unchanged.
 */
export async function addImageDimensions(
  nodes: unknown[],
  slug?: string,
  publicDirs: string[] = PUBLIC_DIRS
): Promise<void> {
  const pending: Promise<void>[] = []
  const visit = (node: unknown) => {
    if (!Array.isArray(node) || typeof node[0] !== 'string') {
      return
    }
    const [tag, props, ...children] = node as Exclude<MinimarkNode, string>
    if (
      IMAGE_TAGS.has(tag) &&
      props &&
      typeof props.src === 'string' &&
      props.width == null &&
      props.height == null
    ) {
      const sitePath = imageSitePath(props.src, slug)
      const file = sitePath ? findPublicFile(sitePath, publicDirs) : null
      if (file) {
        pending.push(
          readImageSize(file).then(size => {
            if (size) {
              props.width = size.width
              props.height = size.height
            }
          })
        )
      }
    }
    children.forEach(visit)
  }
  nodes.forEach(visit)
  await Promise.all(pending)
}
