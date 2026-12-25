<script setup lang="ts">
import { computed } from 'vue'
import {
  getEditionFromHostname,
  getEditionManifestPath,
} from '~~/shared/utils/editions'

let requestURL: URL | null = null

try {
  requestURL = useRequestURL()
} catch {
  requestURL = null
}

const { edition } = getEditionFromHostname(requestURL?.hostname ?? null)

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

useHead({
  htmlAttrs: { lang: edition },
  link: [{ rel: 'manifest', href: getEditionManifestPath(edition) }],
})
useSeoMeta({ ogLocale: edition.replace('-', '_') })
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
