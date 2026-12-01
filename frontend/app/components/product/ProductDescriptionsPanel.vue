<template>
  <section
    v-if="sources.length"
    class="product-descriptions"
    :aria-labelledby="titleId"
  >
    <h2 :id="titleId" class="product-descriptions__title">
      {{ t('product.hero.description.title') }}
    </h2>
    <v-tabs
      v-model="activeTab"
      density="compact"
      color="primary"
      align-tabs="start"
      class="product-descriptions__tabs"
    >
      <v-tab
        v-for="source in sources"
        :key="source"
        :value="source"
        class="text-body-2 font-weight-bold"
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
          class="text-body-2 product-descriptions__body"
          v-html="displayDescription(source)"
        />
        <!-- eslint-enable vue/no-v-html -->
        <v-btn
          v-if="shouldShowToggle(descriptions[source] ?? '')"
          variant="text"
          size="small"
          color="primary"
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
  </section>
</template>

<script setup lang="ts">
import { computed, ref, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import DOMPurify from 'isomorphic-dompurify'
import type { ProductDto } from '~~/shared/api-client'

/**
 * Merchant and referential descriptions of the product, one tab per source.
 * Moved out of the hero with the fiche produit v3; still server-rendered so
 * the text stays in the page HTML.
 */
const props = defineProps<{
  product: ProductDto
}>()

const { t } = useI18n()
const titleId = useId()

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
.product-descriptions {
  padding: 1.1rem 1.25rem;
  border-radius: 16px;
  background: rgb(var(--v-theme-surface));
  border: 1px solid rgba(var(--v-theme-on-surface), 0.12);
}

.product-descriptions__title {
  margin: 0 0 0.5rem;
  font-size: 1.1rem;
  font-weight: 800;
  color: rgba(var(--v-theme-on-surface), 0.92);
}

.product-descriptions__body {
  color: rgba(var(--v-theme-on-surface), 0.8);
  overflow-wrap: break-word;
}
</style>
