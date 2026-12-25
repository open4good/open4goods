<script setup lang="ts">
import { computed } from 'vue'
import {
  getEditionFromHostname,
  getEditionManifestPath,
} from '~~/shared/utils/editions'

const clientErrorToast = useState<string | null>(
  'client-error-toast',
  () => null
)
const isClientErrorToastOpen = computed({
  get: () => Boolean(clientErrorToast.value),
  set: open => {
    if (!open) {
      clientErrorToast.value = null
    }
  },
})

// The host fixes these tags for the whole visit: the browser keeps those of the server.
if (import.meta.server) {
  const { edition } = getEditionFromHostname(useRequestURL().hostname)

  useHead({
    htmlAttrs: { lang: edition },
    link: [{ rel: 'manifest', href: getEditionManifestPath(edition) }],
  })
  useSeoMeta({ ogLocale: edition.replace('-', '_') })
}
</script>

<template>
  <NuxtLayout>
    <NuxtPage />
  </NuxtLayout>
  <v-snackbar
    v-model="isClientErrorToastOpen"
    color="state-error-bg"
    role="alert"
    data-test="client-error-toast"
  >
    {{ clientErrorToast }}
  </v-snackbar>
</template>
