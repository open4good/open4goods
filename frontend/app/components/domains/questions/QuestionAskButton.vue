<template>
  <v-btn
    color="primary"
    variant="tonal"
    prepend-icon="mdi-help-circle-outline"
    class="question-ask-button"
    data-test="question-ask-button"
    @click="navigateTo(target)"
  >
    {{ t('questions.ask') }}
  </v-btn>
</template>

<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

/**
 * "Poser ma question" entry of category and product pages (GOU-2818). The form
 * lives on `/questions`; the vertical and, on a product page, the product name
 * travel as query parameters, so the page stays cacheable HTML. The caller
 * renders it, and its container, only when `questionsEnabled` is on. It is a
 * button that navigates on click, not a link: the form is not crawlable from every product page.
 */
const props = defineProps<{
  verticalId: string
  productName?: string
  source: 'category' | 'product'
}>()

const { t, locale } = useI18n()

const target = computed<RouteLocationRaw>(() => ({
  path: resolveLocalizedRoutePath('questions-hub', locale.value),
  query: {
    vertical: props.verticalId,
    source: props.source,
    ...(props.productName ? { produit: props.productName } : {}),
  },
  hash: '#poser-ma-question',
}))
</script>
