<template>
  <section
    v-if="displayedSources.length"
    class="product-sources"
    :aria-labelledby="headingId"
  >
    <ProductSectionHeader
      :title="t('product.sources.title')"
      :subtitle="t('product.sources.subtitle')"
      :heading-id="headingId"
    />

    <ul class="product-sources__list">
      <li
        v-for="source in displayedSources"
        :key="source.name"
        class="product-sources__item"
        data-testid="product-source"
      >
        <a
          v-if="source.href"
          :href="source.href"
          target="_blank"
          rel="nofollow noopener noreferrer"
          class="product-sources__name"
        >
          {{ source.label }}
        </a>
        <span v-else class="product-sources__name">{{ source.label }}</span>

        <p v-if="source.attribution" class="product-sources__attribution">
          {{ source.attribution }}
        </p>

        <p v-if="source.license" class="product-sources__license">
          <a
            v-if="source.licenseUrl"
            :href="source.licenseUrl"
            target="_blank"
            rel="nofollow noopener noreferrer"
          >
            {{ t('product.sources.license', { license: source.license }) }}
          </a>
          <template v-else>
            {{ t('product.sources.license', { license: source.license }) }}
          </template>
        </p>

        <p
          v-if="source.updatedAt || source.recordUrl"
          class="product-sources__record"
        >
          <span v-if="source.updatedAt" class="product-sources__updated-at">
            {{ t('product.sources.updatedAt', { date: source.updatedAt }) }}
          </span>
          <a
            v-if="source.recordUrl"
            :href="source.recordUrl"
            target="_blank"
            rel="nofollow noopener noreferrer"
            class="product-sources__record-link"
            :aria-label="
              t('product.sources.recordAriaLabel', { source: source.name })
            "
          >
            {{ t('product.sources.record') }}
          </a>
        </p>
      </li>
    </ul>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import ProductSectionHeader from '~/components/product/ProductSectionHeader.vue'
import {
  attributedProductSources,
  displayedProductSource,
  formatSourceDate,
} from '~/composables/useProductSources'
import type { ProductSourceDto } from '~~/shared/api-client'

type DisplayedSource = {
  name: string
  label: string
  href: string | null
  license: string | null
  licenseUrl: string | null
  attribution: string | null
  recordUrl: string | null
  updatedAt: string | null
}

const props = withDefaults(
  defineProps<{
    /**
     * Sources of the product (`datasources.sources`), already sorted. Only those
     * declaring a licence or an attribution are listed.
     */
    sources?: readonly ProductSourceDto[] | null
    headingId?: string
  }>(),
  {
    sources: () => [],
    headingId: 'product-sources-title',
  }
)

const { t, locale } = useI18n()

// The served attribution is in French: the known sources have a translated one
// (GOU-5360). Any other source keeps the served text.
const PRODUCERS_VIA_DATA_GOUV =
  'product.sources.attributions.producersViaDataGouv'
const ATTRIBUTION_KEYS: ReadonlyMap<string, string> = new Map([
  ['fr-indice-durabilite', PRODUCERS_VIA_DATA_GOUV],
  ['fr-indice-reparabilite', PRODUCERS_VIA_DATA_GOUV],
])

const text = (value: string | null | undefined) => {
  const trimmed = typeof value === 'string' ? value.trim() : ''
  return trimmed.length ? trimmed : null
}

const attributionOf = (name: string, served: string | null) => {
  const key = ATTRIBUTION_KEYS.get(name.toLowerCase())
  return served && key ? t(key) : served
}

// Only the sources declaring a licence or an attribution are credited: no
// merchant link, no "unknown licence". Without any, nothing is rendered.
const displayedSources = computed<DisplayedSource[]>(() =>
  attributedProductSources(props.sources).flatMap(source => {
    const name = text(source?.name)
    if (!name) {
      return []
    }
    const { label, href, isBrandSite } = displayedProductSource(name, source, t)
    return [
      {
        name,
        label,
        href: text(href),
        license: text(source.license),
        licenseUrl: text(source.licenseUrl),
        // The label of a brand site already names and links it (GOU-5535).
        attribution: isBrandSite
          ? null
          : attributionOf(name, text(source.attribution)),
        // Record the product was enriched from (GOU-3302).
        recordUrl: isBrandSite ? null : text(source.recordUrl),
        updatedAt: formatSourceDate(source.sourceUpdatedAt, locale.value),
      },
    ]
  })
)
</script>

<style scoped>
.product-sources {
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
}

.product-sources__list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 16rem), 1fr));
  gap: 0.75rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.product-sources__item {
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
  padding: 0.75rem 1rem;
  border-radius: 12px;
  background: rgba(var(--v-theme-surface-primary-050), 0.9);
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.5);
  overflow-wrap: anywhere;
}

.product-sources__name {
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

a.product-sources__name {
  color: rgb(var(--v-theme-action-secondary));
}

.product-sources__attribution,
.product-sources__license,
.product-sources__record {
  margin: 0;
  font-size: 0.85rem;
  color: rgba(var(--v-theme-text-secondary), 0.9);
}

.product-sources__license a {
  color: inherit;
}

.product-sources__record {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.75rem;
}

.product-sources__record-link {
  color: rgb(var(--v-theme-action-secondary));
}
</style>
