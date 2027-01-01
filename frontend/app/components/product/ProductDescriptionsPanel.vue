<template>
  <ProductDescriptionCard v-if="sources.length">
    <v-tabs
      v-model="activeTab"
      density="compact"
      color="action-secondary"
      align-tabs="start"
      class="product-descriptions__tabs"
    >
      <v-tab
        v-for="source in sources"
        :key="source"
        :value="source"
        class="font-weight-bold"
      >
        <img
          v-if="favicons[source]"
          :src="favicons[source]"
          width="16"
          height="16"
          class="mr-2 rounded-circle"
          alt=""
        />
        {{ source }}
      </v-tab>
    </v-tabs>

    <v-window v-model="activeTab" class="product-descriptions__window">
      <v-window-item v-for="source in sources" :key="source" :value="source">
        <!-- eslint-disable vue/no-v-html -->
        <div
          class="product-descriptions__body"
          v-html="displayDescription(source)"
        />
        <!-- eslint-enable vue/no-v-html -->
        <v-btn
          v-if="shouldShowToggle(descriptions[source] ?? '')"
          variant="text"
          size="small"
          color="action-secondary"
          class="mt-2"
          data-test="product-descriptions-toggle"
          @click="toggle(source)"
        >
          {{
            expanded[source]
              ? t('product.hero.description.showLess')
              : t('product.hero.description.showMore')
          }}
        </v-btn>
      </v-window-item>
    </v-window>
  </ProductDescriptionCard>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import DOMPurify from 'isomorphic-dompurify'
import ProductDescriptionCard from './ProductDescriptionCard.vue'
import type { ProductDto } from '~~/shared/api-client'

/**
 * Merchant and referential descriptions of the product, one tab per source.
 * Moved out of the hero with the fiche produit v3; still server-rendered so
 * the text stays in the page HTML. The page shows it only on a product without
 * a Nudger text (`ProductFactualSummary`).
 */
const props = defineProps<{
  product: ProductDto
}>()

const { t } = useI18n()

const DESCRIPTION_MAX_CHARS = 280

const descriptions = computed<Record<string, string>>(
  () => props.product.datasources?.descriptions ?? {}
)
const favicons = computed<Record<string, string>>(
  () => props.product.datasources?.favicons ?? {}
)
const sources = computed(() => Object.keys(descriptions.value))

const activeTab = ref<string | null>(sources.value[0] ?? null)
const expanded = ref<Record<string, boolean>>({})

/** Merchant HTML is untrusted: every rendering goes through DOMPurify. */
const sanitizeDescription = (html: string): string =>
  DOMPurify.sanitize(html, { ADD_ATTR: ['target', 'rel'] })

/** Text of the description with every tag removed, entities kept escaped. */
const toPlainText = (html: string): string =>
  DOMPurify.sanitize(html, { ALLOWED_TAGS: [], ALLOWED_ATTR: [] })

const shouldShowToggle = (description: string): boolean =>
  toPlainText(description).length > DESCRIPTION_MAX_CHARS

const displayDescription = (source: string): string => {
  const description = descriptions.value[source] ?? ''
  if (expanded.value[source] || !shouldShowToggle(description)) {
    return sanitizeDescription(description)
  }
  return `${toPlainText(description).substring(0, DESCRIPTION_MAX_CHARS).trim()}...`
}

const toggle = (source: string) => {
  expanded.value[source] = !expanded.value[source]
}
</script>

<style scoped>
.product-descriptions__body {
  max-width: var(--layout-reading-max-width);
  color: rgba(var(--v-theme-on-surface), 0.8);
  overflow-wrap: break-word;
}
</style>
