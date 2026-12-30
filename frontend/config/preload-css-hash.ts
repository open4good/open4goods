interface PreloadChunk {
  imports: string[]
  dynamicImports: string[]
}

interface ChunkMetadata {
  importedCss: Set<string>
}

/**
 * Style sheets that Vite writes into the `__vite__mapDeps` list of `fileName`: those of every chunk a dynamic import
 * of `fileName` loads, with their static imports, as Vite walks them for the preload. Sorted, without duplicates.
 */
export const preloadedCssFiles = (
  fileName: string,
  chunks: Record<string, PreloadChunk>,
  cssOf: (fileName: string) => Iterable<string>
): string[] => {
  const owner = chunks[fileName]
  if (!owner) {
    return []
  }
  const visited = new Set([fileName])
  const css = new Set<string>()
  const visit = (dependency: string) => {
    const chunk = chunks[dependency]
    if (!chunk || visited.has(dependency)) {
      return
    }
    visited.add(dependency)
    for (const file of cssOf(dependency)) {
      css.add(file)
    }
    chunk.imports.forEach(visit)
  }
  owner.dynamicImports.forEach(visit)
  return [...css].sort()
}

/**
 * Puts the names of the preloaded style sheets in the hash of a JavaScript chunk. Vite writes them into
 * `__vite__mapDeps` after hashing and hashes only their number (`css:<key>:<count>`): a style sheet that changes
 * changed the bytes of the chunks that preload it without changing their name, so a browser kept the old file
 * under that name for a year (GOU-5641). Client build only.
 */
export const preloadCssHashPlugin = () => {
  let chunks: Record<string, PreloadChunk> = {}
  const metadata = new Map<string, ChunkMetadata>()
  return {
    name: 'nudger:preload-css-hash',
    apply: 'build' as const,
    applyToEnvironment: (environment: { name: string }) =>
      environment.name === 'client',
    renderStart() {
      chunks = {}
      metadata.clear()
    },
    renderChunk(
      _code: string,
      chunk: { fileName: string; viteMetadata?: ChunkMetadata },
      _options: unknown,
      meta: { chunks: Record<string, PreloadChunk> }
    ) {
      chunks = meta.chunks
      // The same object Vite fills during this render (`vite:css`), read in `augmentChunkHash`.
      if (chunk.viteMetadata) {
        metadata.set(chunk.fileName, chunk.viteMetadata)
      }
      return null
    },
    augmentChunkHash(chunk: { fileName: string }) {
      const css = preloadedCssFiles(
        chunk.fileName,
        chunks,
        fileName => metadata.get(fileName)?.importedCss ?? []
      )
      return css.length ? css.join(',') : undefined
    },
  }
}
