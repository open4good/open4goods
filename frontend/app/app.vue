<script setup lang="ts">
import { computed } from 'vue'
import { getDomainLanguageFromHostname } from '~~/shared/utils/domain-language'

let requestURL: URL | null = null

try {
  requestURL = useRequestURL()
} catch {
  requestURL = null
}

const documentLanguage = computed(
  () =>
    getDomainLanguageFromHostname(requestURL?.hostname ?? null).domainLanguage
)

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

// PROTOTYPE GOU-4593: board state as a class on <html> (proto-on, proto-b), read by proto-planche.css.
const protoPlanche = useProtoPlanche()

useHead(() => ({
  htmlAttrs: {
    lang: documentLanguage.value || 'fr',
    class: protoPlanche.on.value
      ? `proto-on${protoPlanche.b.value ? ' proto-b' : ''}`
      : undefined,
  },
}))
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
