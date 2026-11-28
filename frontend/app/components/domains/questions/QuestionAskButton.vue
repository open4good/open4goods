<template>
  <v-btn
    v-if="enabled"
    :to="target"
    color="primary"
    variant="tonal"
    prepend-icon="mdi-help-circle-outline"
    class="question-ask-button"
    data-test="question-ask-button"
  >
    {{ t('questions.ask') }}
  </v-btn>
</template>

<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'

/**
 * "Poser ma question" entry of category and product pages (GOU-2818). The form
 * lives on `/questions`; the vertical and, on a product page, the product name
 * travel as query parameters, so the page stays cacheable HTML.
 */
const props = defineProps<{
  verticalId: string
  productName?: string
  source: 'category' | 'product'
}>()

const { t } = useI18n()
const enabled = computed(() =>
  Boolean(useRuntimeConfig().public.questionsEnabled)
)

const target = computed<RouteLocationRaw>(() => ({
  path: '/questions',
  query: {
    vertical: props.verticalId,
    source: props.source,
    ...(props.productName ? { produit: props.productName } : {}),
  },
  hash: '#poser-ma-question',
}))
</script>
