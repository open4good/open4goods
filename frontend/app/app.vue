<script setup lang="ts">
import { computed } from 'vue'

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
