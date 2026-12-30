import * as mdiIcons from '@mdi/js'

const MDI_IMPORT = /import\s*\{([^}]*)\}\s*from\s*['"]@mdi\/js['"];?/g
const SPECIFIER = /^(mdi[A-Za-z0-9]+)(?:\s+as\s+([A-Za-z_$][\w$]*))?$/
const VIRTUAL_PREFIX = 'virtual:nudger-mdi/'
const RESOLVED_PREFIX = `\0${VIRTUAL_PREFIX}`

const iconPaths = mdiIcons as Record<string, string>

/**
 * Rewrites `import { mdiX, mdiY as y } from '@mdi/js'` into one import per icon, each from a
 * module that exports that path only. Rollup places a module in a single chunk: imported whole,
 * `@mdi/js` landed in the entry chunk with every icon a component of the entry, the lazy icon
 * table or a page chunk uses (GOU-4343). Per icon, each path goes to the chunks that use it.
 * Throws on a name `@mdi/js` does not export. Other forms (namespace import, re-export) are
 * left as they are.
 */
export const rewriteMdiImports = (code: string): string | null => {
  if (!code.includes('@mdi/js')) {
    return null
  }
  let changed = false
  const rewritten = code.replace(
    MDI_IMPORT,
    (statement, specifiers: string) => {
      changed = true
      const imports = specifiers
        .split(',')
        .map(specifier => specifier.trim())
        .filter(Boolean)
        .map(specifier => {
          const match = SPECIFIER.exec(specifier)
          if (!match || typeof iconPaths[match[1]!] !== 'string') {
            throw new Error(`Unknown @mdi/js import: ${specifier}`)
          }
          const [, name, local = name] = match
          return `import ${local} from '${VIRTUAL_PREFIX}${name}';`
        })
      // Same line count, so that the lines after the statement keep their position.
      const newlines = '\n'.repeat(statement.split('\n').length - 1)
      return `${imports.join(' ')}${newlines}`
    }
  )
  return changed ? rewritten : null
}

/** Whether a module id is the module of one icon, as `mdiIconModulesPlugin` resolves it. */
export const isMdiIconModule = (id: string): boolean =>
  id.startsWith(RESOLVED_PREFIX)

/** Vite plugin of `rewriteMdiImports`, build only. */
export const mdiIconModulesPlugin = {
  name: 'nudger:mdi-icon-modules',
  enforce: 'post' as const,
  apply: 'build' as const,
  resolveId(id: string) {
    return id.startsWith(VIRTUAL_PREFIX) ? `\0${id}` : null
  },
  load(id: string) {
    if (!id.startsWith(RESOLVED_PREFIX)) {
      return null
    }
    const path = iconPaths[id.slice(RESOLVED_PREFIX.length)]
    return typeof path === 'string'
      ? `export default ${JSON.stringify(path)}`
      : null
  },
  transform(code: string, id: string) {
    if (id.includes('/node_modules/')) {
      return null
    }
    const rewritten = rewriteMdiImports(code)
    return rewritten === null ? null : { code: rewritten, map: null }
  },
}
