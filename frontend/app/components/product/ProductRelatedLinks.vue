<template>
  <v-card
    v-if="hasContent"
    class="product-related-links"
    variant="flat"
    data-testid="product-related-links"
  >
    <v-card-title class="text-h6">
      {{ t('product.relatedLinks.title') }}
    </v-card-title>
    <v-card-text>
      <nav
        class="d-flex flex-wrap ga-2 mb-4"
        :aria-label="t('product.relatedLinks.navLabel')"
      >
        <v-btn
          v-if="subCategory"
          :to="subCategory.href"
          variant="tonal"
          color="primary"
          size="small"
          data-testid="product-subcategory-link"
        >
          {{ subCategory.title }}
        </v-btn>
        <v-btn
          v-if="verticalHomePath"
          :to="verticalHomePath"
          variant="text"
          size="small"
        >
          {{
            t('product.relatedLinks.allOfVertical', { vertical: verticalTitle })
          }}
        </v-btn>
      </nav>

      <template v-if="products.length">
        <h3 class="text-subtitle-1 mb-2">
          {{ productsHeading }}
        </h3>
        <ul class="product-related-links__list">
          <li v-for="item in products" :key="item.fullSlug">
            <NuxtLink :to="item.fullSlug">
              {{ item.title }}
            </NuxtLink>
          </li>
        </ul>
      </template>

      <template v-if="guideLinks.length">
        <h3 class="text-subtitle-1 mt-4 mb-2">
          {{ t('product.relatedLinks.guides') }}
        </h3>
        <ul class="product-related-links__list">
          <li v-for="guide in guideLinks" :key="guide.href">
            <NuxtLink :to="guide.href">{{ guide.label }}</NuxtLink>
          </li>
        </ul>
      </template>
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import type { RelatedProductLink } from '~/utils/_related-links'
import { humanizeSlug } from '~/utils/_product-title'

const props = defineProps<{
  products: RelatedProductLink[]
  subCategory: { title: string; href: string } | null
  verticalHomeUrl: string
  verticalTitle: string
  guides: string[]
}>()

const { t, locale } = useI18n()

const productsHeading = computed(() =>
  props.subCategory
    ? t('product.relatedLinks.sameSubCategory', {
        subCategory: props.subCategory.title,
      })
    : t('product.relatedLinks.sameVertical', { vertical: props.verticalTitle })
)

// verticalHomeUrl may come without its leading slash ("frigos"). NuxtLink
// resolves such a path against the product URL, which made every product page
// link to /frigos/frigos and /frigos/frigos/<guide> (404s seen in Search Console).
const verticalHomePath = computed(() => {
  const segment = props.verticalHomeUrl?.trim().replace(/^\/+|\/+$/g, '')
  return segment ? `/${segment}` : ''
})

const guideLinks = computed(() =>
  verticalHomePath.value
    ? (props.guides ?? []).map(slug => ({
        label: humanizeSlug(slug, locale.value) || slug,
        href: `${verticalHomePath.value}/${slug.replace(/^\/+/, '')}`,
      }))
    : []
)

const hasContent = computed(
  () =>
    (props.products?.length ?? 0) > 0 ||
    guideLinks.value.length > 0 ||
    Boolean(props.subCategory)
)
</script>

<style scoped lang="sass">
.product-related-links__list
  columns: 2 260px
  list-style: none
  margin: 0
  padding: 0

  li
    padding-block: 4px
    break-inside: avoid
</style>
