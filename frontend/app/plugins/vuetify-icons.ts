import { h, shallowRef } from 'vue'

import { noteSsrStateWrite } from '~/utils/_ssr-html-cache'

type VuetifyIconProps = {
  icon?: unknown
  tag: string
}

type VuetifyOptionsWithIcons = {
  icons?: {
    defaultSet?: string
    sets?: Record<string, { component: (props: VuetifyIconProps) => unknown }>
  }
}

type MdiIconTable = Readonly<Record<string, string>>

const ICON_PATHS_STATE_KEY = 'nudger:svg-icon-paths'
/** Key of that state in `payload.state`, where `useState` prefixes it. */
const ICON_PATHS_PAYLOAD_KEY = `$s${ICON_PATHS_STATE_KEY}`

const loadMdiIconTable = async (): Promise<MdiIconTable> =>
  (await import('~/utils/mdi-icons')).mdiIconPaths

/**
 * Resolves `mdi-*` names to SVG paths without the full table in the entry chunk (GOU-4343).
 * The server reads the table and writes the path of each icon it renders into the payload;
 * the client hydrates from those paths, so `d` matches the server HTML, and loads the table
 * once the app is idle, or as soon as an icon the server did not render needs it (menus,
 * dialogs, client-only blocks, later pages). Such an icon renders empty until then.
 */
const createMdiIconResolver = (
  renderedPaths: Record<string, string>,
  serverTable: MdiIconTable | null
) => {
  if (serverTable) {
    return {
      resolve: (name: string) => {
        const path = serverTable[name] ?? ''
        if (path) {
          renderedPaths[name] = path
          // A menu served from memory writes its icons again (GOU-5559).
          noteSsrStateWrite(ICON_PATHS_PAYLOAD_KEY, name, path)
        }
        return path
      },
      load: () => Promise.resolve(),
    }
  }

  const table = shallowRef<MdiIconTable | null>(null)
  let loading: Promise<void> | undefined

  const load = () =>
    (loading ??= loadMdiIconTable().then(
      loaded => {
        table.value = loaded
      },
      () => {
        // A failed chunk request (offline, deploy) is tried again by the next missing icon.
        loading = undefined
      }
    ))

  return {
    resolve: (name: string) => {
      // Read before the table: an icon of the server HTML does not render again when it loads.
      const rendered = renderedPaths[name]
      if (rendered !== undefined) {
        return rendered
      }
      if (table.value) {
        return table.value[name] ?? ''
      }
      void load()
      return ''
    },
    load,
  }
}

const createMdiSvgIconSet = (resolve: (name: string) => string) => ({
  component: (props: VuetifyIconProps) =>
    h(props.tag, { style: null }, [
      h(
        'svg',
        {
          class: 'v-icon__svg',
          xmlns: 'http://www.w3.org/2000/svg',
          viewBox: '0 0 24 24',
          role: 'img',
          'aria-hidden': 'true',
        },
        [
          h('path', {
            d:
              typeof props.icon === 'string' && props.icon.startsWith('mdi-')
                ? resolve(props.icon)
                : props.icon,
          }),
        ]
      ),
    ]),
})

export default defineNuxtPlugin({
  name: 'nudger:vuetify-icons',
  order: 20,
  async setup(nuxtApp) {
    const renderedPaths = useState<Record<string, string>>(
      ICON_PATHS_STATE_KEY,
      () => ({})
    )
    // A plain object, outside the reactive payload: on the server, the icons fill it while
    // the page renders, before the payload is serialised.
    const paths: Record<string, string> = { ...renderedPaths.value }
    if (import.meta.server) {
      renderedPaths.value = paths
    }
    const resolver = createMdiIconResolver(
      paths,
      import.meta.server ? await loadMdiIconTable() : null
    )

    if (import.meta.client) {
      onNuxtReady(() => resolver.load())
    }

    nuxtApp.hook('vuetify:before-create', ({ vuetifyOptions }) => {
      const options = vuetifyOptions as VuetifyOptionsWithIcons

      options.icons = {
        ...options.icons,
        defaultSet: 'mdi-svg',
        sets: {
          ...options.icons?.sets,
          'mdi-svg': createMdiSvgIconSet(resolver.resolve),
        },
      }
    })
  },
})
