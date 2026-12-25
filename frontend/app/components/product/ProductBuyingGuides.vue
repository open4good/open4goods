<template>
  <section
    v-if="guides.length"
    class="product-buying-guides"
    :aria-labelledby="titleId"
    data-testid="product-buying-guides"
  >
    <ProductSectionHeader
      :title="t('product.buyingGuides.title')"
      :heading-id="titleId"
    />
    <ul class="product-buying-guides__list">
      <li v-for="guide in guides" :key="guide.href">
        <NuxtLink :to="guide.href" @click="trackGuideClick(guide.slug)">
          {{ guide.label }}
        </NuxtLink>
      </li>
    </ul>
  </section>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import ProductSectionHeader from '~/components/product/ProductSectionHeader.vue'
import { useVerticalsLinks } from '~/composables/categories/useVerticalsLinks'
import { useAnalytics } from '~/composables/useAnalytics'
import { humanizeSlug } from '~/utils/_product-title'

const props = defineProps<{
  verticalId: string
}>()

const { t, locale } = useI18n()
const { trackEvent } = useAnalytics()
const titleId = useId()
// Already loaded for the footer: no request of its own.
const verticals = await useVerticalsLinks()

const guides = computed(() =>
  (
    verticals.value.find(vertical => vertical.id === props.verticalId)
      ?.guides ?? []
  ).map(({ slug, title, href }) => ({
    slug,
    href,
    label: title || humanizeSlug(slug, locale.value) || slug,
  }))
)

const trackGuideClick = (guide: string) => {
  trackEvent('guide-click', {
    props: { guide, vertical: props.verticalId, pageType: 'product' },
  })
}
</script>

<style scoped lang="sass">
.product-buying-guides
  display: flex
  flex-direction: column
  gap: var(--space-16)

  &__list
    margin: 0
    padding: 0
    list-style: none

    a
      display: inline-block
      padding-block: var(--space-4)
      color: rgb(var(--v-theme-text-link))
      text-underline-offset: 2px
      text-wrap: pretty

      &:focus-visible
        outline: 2px solid rgb(var(--v-theme-focus-ring))
        outline-offset: 2px
</style>
