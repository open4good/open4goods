<template>
  <section class="product-hero">
    <!--
      No <Transition appear> here: Vue SSR wraps appear transitions in an inert
      <template>, so the whole hero (and its LCP image) stayed invisible until
      hydration and then pushed the page down (CLS 0.67 on mobile).
      Layout (fiche produit v3): gallery on the left, the decision on the
      right. Below 960px the decision column dissolves (display: contents) so
      its blocks can be ordered around the gallery: title, gallery, buy box,
      verdict. The order is CSS only, the same from the server render on; a
      block stays hidden until the ones placed above it are parsed.
    -->
    <div
      class="product-hero__layout"
      :class="{ 'product-hero__layout--no-media': galleryItems.length === 0 }"
    >
      <div v-if="galleryItems.length > 0" class="product-hero__media">
        <Transition name="fade">
          <ProductHeroInlineGallery
            v-if="showInlineGallery"
            v-model:index="activeInlineGalleryIndex"
            :items="galleryItems"
            :start-index="activeInlineGalleryIndex"
            @close="handleCloseInlineGallery"
          />
        </Transition>
        <ProductHeroGallery
          class="product-hero__gallery"
          :product="product"
          :title="heroTitle"
          @open-inline-gallery="handleOpenInlineGallery"
        />
      </div>

      <div class="product-hero__decision">
        <header class="product-hero__heading">
          <CategoryNavigationBreadcrumbs
            v-if="visibleBreadcrumbs.length"
            v-bind="heroBreadcrumbProps"
            class="product-hero__breadcrumbs"
          />
          <ProductDesignation
            :product="product"
            variant="page"
            title-tag="h1"
            title-class="product-hero__title"
            description-class="product-hero__short-description"
          />
          <!-- Only with the slug front-api gives, never one built from the
               name (GOU-4664); without it, the h1 alone names the brand. -->
          <p
            v-if="brandPagePath"
            class="product-hero__brand text-body-medium"
            data-test="product-hero-brand"
          >
            {{ t('product.hero.brandLabel') }}
            {{ ' ' }}
            <NuxtLink :to="brandPagePath" class="product-hero__brand-link">{{
              productBrandName
            }}</NuxtLink>
          </p>
        </header>

        <ul
          v-if="popularAttributes.length"
          class="product-hero__specs"
          role="list"
        >
          <li
            v-for="attribute in popularAttributes"
            :key="attribute.key"
            class="product-hero__spec"
          >
            <span class="product-hero__spec-label">{{ attribute.label }}</span>
            <ProductAttributeSourcingLabel
              class="product-hero__spec-value"
              :sourcing="attribute.sourcing"
              :value="attribute.value"
              :enable-tooltip="false"
            />
          </li>
        </ul>

        <ProductHeroVerdict
          v-if="hasCategory"
          class="product-hero__verdict"
          :product="product"
          :impact-score="impactScore"
          @navigate="scrollToSectionId"
        />

        <ProductVariantSelector
          v-if="product.base?.variants"
          class="product-hero__variants"
          :product="product"
        />

        <div v-if="!hidePricingPanel" class="product-hero__buy">
          <ProductHeroPricing :product="product" />
        </div>

        <ProductHeroAlternative
          v-if="alternative"
          class="product-hero__alternative"
          :alternative="alternative"
          :reference-gtin="product.gtin"
        />

        <div class="product-hero__actions">
          <v-btn
            v-if="hasCategory"
            class="product-hero__compare-button"
            :class="{
              'product-hero__compare-button--active': isCompareSelected,
            }"
            variant="outlined"
            :aria-pressed="isCompareSelected"
            :aria-label="compareButtonAriaLabel"
            :title="compareButtonTitle"
            :disabled="isCompareDisabled"
            @click="toggleCompare"
          >
            <v-icon :icon="compareButtonIcon" size="20" start />
            {{ compareButtonText }}
          </v-btn>
          <button
            v-if="hasCategory"
            type="button"
            class="product-hero__more-characteristics"
            @click="handleMoreCharacteristicsClick"
          >
            {{ t('product.hero.moreCharacteristics') }}
          </button>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, ref, type PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import { mdiMinus, mdiPlus } from '@mdi/js'
import CategoryNavigationBreadcrumbs from '~/components/category/navigation/CategoryNavigationBreadcrumbs.vue'
import ProductHeroPricing from '~/components/product/ProductHeroPricing.vue'
import ProductDesignation from '~/components/product/ProductDesignation.vue'
import ProductHeroVerdict from '~/components/product/ProductHeroVerdict.vue'
import ProductHeroAlternative from '~/components/product/ProductHeroAlternative.vue'
import {
  MAX_COMPARE_ITEMS,
  useProductCompareStore,
  type CompareListBlockReason,
} from '~/stores/useProductCompareStore'
import { useProductCompareSelection } from '~/composables/useProductCompareSelection'
import ProductAttributeSourcingLabel from '~/components/product/attributes/ProductAttributeSourcingLabel.vue'
import {
  formatAttributeValue,
  resolvePopularAttributes,
} from '~/utils/_product-attributes'
import {
  resolveProductLongName,
  resolveProductShortName,
} from '~/utils/_product-title-resolver'
import { useProductGallery } from '~/composables/useProductGallery'
import { useHeroAlternative } from '~/composables/useHeroAlternative'

import type {
  AttributeConfigDto,
  ProductAttributeSourceDto,
  ProductDto,
} from '~~/shared/api-client'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

export interface ProductHeroBreadcrumb {
  title: string
  link?: string
}

const ProductHeroGallery = defineAsyncComponent(
  () => import('~/components/product/ProductHeroGallery.vue')
)
// Phones only: the pages of the other categories do not load it
const ProductVariantSelector = defineAsyncComponent(
  () => import('~/components/product/ProductVariantSelector.vue')
)
const ProductHeroInlineGallery = defineAsyncComponent(
  () => import('~/components/product/ProductHeroInlineGallery.vue')
)

const props = defineProps({
  product: {
    type: Object as PropType<ProductDto>,
    required: true,
  },
  /** Category of the product, for the better-rated alternative. */
  verticalId: {
    type: String,
    default: '',
  },
  breadcrumbs: {
    type: Array as PropType<ProductHeroBreadcrumb[]>,
    default: () => [],
  },
  popularAttributes: {
    type: Array as PropType<AttributeConfigDto[]>,
    default: () => [],
  },
  impactScore: {
    type: Number,
    default: null,
  },
  hasCategory: {
    type: Boolean,
    default: false,
  },
  hidePricingPanel: {
    type: Boolean,
    default: false,
  },
})

const { t, te, n, locale } = useI18n()

const scrollToSectionId = (sectionId: string) => {
  const targetId = sectionId === 'price' ? 'prix' : sectionId
  const element = document.getElementById(targetId)
  if (element) {
    const offset = 120
    const top = element.getBoundingClientRect().top + window.scrollY - offset
    window.scrollTo({ top, behavior: 'smooth' })
  }
}

const handleMoreCharacteristicsClick = () => {
  const element =
    document.getElementById('caracteristiques') ||
    document.querySelector('.product-attributes')

  if (element) {
    const offset = 120
    const top = element.getBoundingClientRect().top + window.scrollY - offset
    window.scrollTo({ top, behavior: 'smooth' })
  }
}

const normalizeString = (value: string | null | undefined) =>
  typeof value === 'string' ? value.trim() : ''

const heroTitle = computed(() => {
  return resolveProductLongName(props.product, locale.value)
})

// Product Gallery Logic
const { galleryItems } = useProductGallery(
  computed(() => props.product),
  heroTitle.value,
  t
)
const showInlineGallery = ref(false)
const activeInlineGalleryIndex = ref(0)

const handleOpenInlineGallery = (index: number) => {
  activeInlineGalleryIndex.value = index
  showInlineGallery.value = true
}

const handleCloseInlineGallery = () => {
  showInlineGallery.value = false
}

const productBrandName = computed(() =>
  normalizeString(props.product.identity?.brand)
)
const productModelName = computed(() =>
  normalizeString(props.product.identity?.model)
)
const brandPagePath = computed(() => {
  const slug = normalizeString(props.product.identity?.brandSlug)
  return slug && productBrandName.value
    ? resolveLocalizedRoutePath('marques-slug', locale.value, { slug })
    : null
})
const brandModelLine = computed(() => {
  const parts = [productBrandName.value, productModelName.value].filter(
    value => value.length
  )
  return parts.join(' - ')
})

const { alternative } = useHeroAlternative(
  computed(() => props.product),
  computed(() => props.verticalId)
)

type DisplayedAttribute = { key: string; label: string; value: string }

type HeroAttribute = DisplayedAttribute & {
  flag?: string | null
  tooltip?: string
  sourcing?: ProductAttributeSourceDto | null
  enableTooltip?: boolean
  showLabel?: boolean
  icon?: string
}

const popularAttributeConfigs = computed(() => props.popularAttributes ?? [])

const resolveIndexedAttributeSourcing = (
  key: string
): ProductAttributeSourceDto | null => {
  const indexedAttributes = props.product.attributes?.indexedAttributes ?? {}

  if (key in indexedAttributes && indexedAttributes[key]?.sourcing) {
    return indexedAttributes[key]?.sourcing ?? null
  }

  if (key.includes('.')) {
    const segments = key.split('.')
    const lastSegment = segments[segments.length - 1]
    if (lastSegment && indexedAttributes[lastSegment]?.sourcing) {
      return indexedAttributes[lastSegment]?.sourcing ?? null
    }
  }

  return null
}

const popularAttributes = computed<HeroAttribute[]>(() =>
  resolvePopularAttributes(props.product, popularAttributeConfigs.value)
    .map((attribute): HeroAttribute | null => {
      const value = formatAttributeValue(attribute, t, n, locale.value)
      if (!value) {
        return null
      }

      const sourcing = resolveIndexedAttributeSourcing(attribute.key)

      return {
        key: attribute.key,
        label: attribute.label,
        value,
        sourcing,
        enableTooltip: false,
      }
    })
    .filter((attribute): attribute is HeroAttribute => attribute != null)
)

const compareStore = useProductCompareStore()
const { isSelected: isCompareSelected, eligibility: compareEligibility } =
  useProductCompareSelection(() => props.product)

const reasonMessage = (reason: CompareListBlockReason | undefined) => {
  switch (reason) {
    case 'limit-reached':
      return t('category.products.compare.limitReached', {
        count: MAX_COMPARE_ITEMS,
      })
    case 'vertical-mismatch':
      return t('category.products.compare.differentCategory')
    case 'missing-identifier':
      return t('category.products.compare.missingIdentifier')
    default:
      return t('product.hero.compare.add')
  }
}

const compareButtonText = computed(() =>
  isCompareSelected.value
    ? t('product.hero.compare.remove')
    : t('product.hero.compare.add')
)

const compareButtonTitle = computed(() => {
  if (isCompareSelected.value) {
    return t('product.hero.compare.remove')
  }

  if (!compareEligibility.value.success) {
    return reasonMessage(compareEligibility.value.reason)
  }

  return t('product.hero.compare.add')
})

const compareButtonAriaLabel = computed(() => {
  const productName =
    heroTitle.value ||
    resolveProductShortName(props.product, locale.value) ||
    ''

  if (isCompareSelected.value) {
    if (te('product.hero.compare.ariaSelected')) {
      return t('product.hero.compare.ariaSelected', { name: productName })
    }

    return t('product.hero.compare.remove')
  }

  if (!compareEligibility.value.success) {
    return reasonMessage(compareEligibility.value.reason)
  }

  if (te('product.hero.compare.ariaAdd')) {
    return t('product.hero.compare.ariaAdd', { name: productName })
  }

  return t('product.hero.compare.add')
})

const compareButtonIcon = computed(() =>
  isCompareSelected.value ? mdiMinus : mdiPlus
)

const isCompareDisabled = computed(
  () => !isCompareSelected.value && !compareEligibility.value.success
)

const toggleCompare = () => {
  if (isCompareDisabled.value) {
    return
  }

  compareStore.toggleProduct(props.product)
}

const itemIsProduct = (
  breadcrumb: ProductHeroBreadcrumb,
  productTitle: string,
  productSlug: string
) => {
  const rawTitle = breadcrumb?.title ?? breadcrumb?.link ?? ''
  const trimmedTitle = rawTitle.toString().trim()
  const titleValue = trimmedTitle.length
    ? trimmedTitle
    : t('product.hero.missingBreadcrumbTitle')

  if (!titleValue.trim().length) {
    return false
  }

  const normalizedTitle = titleValue.trim().toLowerCase()
  const normalizedLinkValue =
    breadcrumb?.link?.toString().trim().toLowerCase() ?? ''

  const matchesProductTitle = productTitle.length
    ? normalizedTitle === productTitle
    : false
  const matchesProductLink = productSlug.length
    ? normalizedLinkValue.endsWith(productSlug)
    : false

  return matchesProductTitle || matchesProductLink
}

const fullBreadcrumbs = computed<ProductHeroBreadcrumb[]>(() => {
  const normalizedProductTitle = heroTitle.value.trim().toLowerCase()
  const normalizedProductSlug = (
    props.product.fullSlug ??
    props.product.slug ??
    ''
  )
    .trim()
    .toLowerCase()

  const baseCrumbs = props.breadcrumbs.reduce<ProductHeroBreadcrumb[]>(
    (acc, breadcrumb) => {
      const rawTitle = breadcrumb?.title ?? breadcrumb?.link ?? ''
      const trimmedTitle = rawTitle.toString().trim()
      const titleValue = trimmedTitle.length
        ? trimmedTitle
        : t('product.hero.missingBreadcrumbTitle')

      if (!titleValue.trim().length) {
        return acc
      }

      const isProduct = itemIsProduct(
        breadcrumb,
        normalizedProductTitle,
        normalizedProductSlug
      )

      if (isProduct) {
        return acc
      }

      const trimmedLink = breadcrumb?.link?.toString().trim() ?? ''
      const normalizedLink = trimmedLink
        ? trimmedLink.startsWith('http')
          ? trimmedLink
          : trimmedLink.startsWith('/')
            ? trimmedLink
            : `/${trimmedLink}`
        : undefined

      acc.push({
        title: titleValue,
        link: normalizedLink,
      })

      return acc
    },
    []
  )

  const modelTitle = productModelName.value.trim()
  const brandModelTitle = brandModelLine.value.trim()
  const heroFallback = heroTitle.value.trim()
  const finalTitle = modelTitle.length
    ? modelTitle
    : brandModelTitle.length
      ? brandModelTitle
      : heroFallback

  if (finalTitle.length) {
    const normalizedFinal = finalTitle.toLowerCase()
    const hasDuplicate = baseCrumbs.some(
      crumb => crumb.title.trim().toLowerCase() === normalizedFinal
    )

    if (!hasDuplicate) {
      baseCrumbs.push({
        title: finalTitle,
      })
    }
  }

  return baseCrumbs
})

const visibleBreadcrumbs = computed<ProductHeroBreadcrumb[]>(() => {
  const crumbs = [...fullBreadcrumbs.value]
  // Remove the last item if it's the product (which fullBreadcrumbs ensures is at the end)
  // We identify it by checking if it matches the generated finalTitle or simply by removing the last element
  // since fullBreadcrumbs logic guarantees the product is appended if missing, or preserved if present.
  // The user wants to remove the "terminal model name".

  // If the list is empty or has only 1 item (the product itself), we might end up with empty list.
  if (crumbs.length > 0) {
    // Check if the last item is indeed the product.
    // In fullBreadcrumbs we push the product if distinct.
    // If props.breadcrumbs contained the product, it was excluded from loop but added back?
    // Wait, the loop excludes it (L766-774).
    // Then L811 adds it back.
    // So yes, the last item is ALWAYS the product (unless props.breadcrumbs was empty AND product has no name? Unlikely).
    crumbs.pop()
  }

  // Limit to maximum 3 elements (the 3 last ones)
  return crumbs.slice(-3)
})

const heroBreadcrumbProps = computed(() => ({
  items: visibleBreadcrumbs.value,
  ariaLabel: t('product.hero.breadcrumbAriaLabel'),
  // The product, named by the h1, is left out: the last item is its category.
  linkLast: true,
}))
</script>

<style scoped>
.product-hero {
  position: relative;
}

.product-hero__layout {
  display: grid;
  grid-template-columns: minmax(0, 6fr) minmax(0, 5fr);
  gap: clamp(1.5rem, 3vw, 3rem);
  align-items: start;
}

.product-hero__layout--no-media {
  grid-template-columns: minmax(0, 1fr);
  max-width: 760px;
}

.product-hero__media {
  position: relative;
  min-width: 0;
}

/* The gallery follows the decision column while it scrolls by. */
@media (min-width: 960px) {
  .product-hero__media {
    position: sticky;
    top: 88px;
  }
}

.product-hero__gallery {
  min-width: 0;
}

.product-hero__decision {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  min-width: 0;
}

.product-hero__heading {
  display: flex;
  flex-direction: column;
  gap: 0.4rem;
  min-width: 0;
}

/* The shared breadcrumbs centre themselves; the hero aligns them on the title. */
.product-hero__breadcrumbs {
  justify-content: flex-start;
  margin: 0;
  color: rgba(var(--v-theme-on-surface), 0.72);
}

/* DA v1 (GOU-4090): the translucent crumbs are 4.35:1 on the page; the role is opaque. */
.v-theme--nudger-v1 .product-hero__breadcrumbs,
.v-theme--dark-v1 .product-hero__breadcrumbs {
  color: rgb(var(--v-theme-text-secondary));
}

.product-hero__heading :deep(.product-hero__title) {
  margin: 0;
  font-size: clamp(1.6rem, 2.4vw, 2.15rem);
  font-weight: 700;
  line-height: 1.12;
  /* Aligned with the breadcrumbs: a global rule centres h1 on phones. */
  text-align: left;
  color: rgba(var(--v-theme-on-surface), 0.95);
  overflow-wrap: break-word;
}

.product-hero__heading :deep(.product-hero__short-description) {
  margin: 0.3rem 0 0;
  font-size: 1.05rem;
  color: rgba(var(--v-theme-on-surface), 0.78);
}

.product-hero__brand {
  margin: 0;
  color: rgb(var(--v-theme-text-secondary));
}

/* 24 px target (WCAG 2.5.8), in width too: "LG" is narrower. */
.product-hero__brand-link {
  display: inline-flex;
  align-items: center;
  min-width: 24px;
  min-height: 24px;
  color: rgb(var(--v-theme-text-link));
  text-decoration: underline;
  text-underline-offset: 2px;
  overflow-wrap: anywhere;
}

.product-hero__specs {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.product-hero__spec {
  display: inline-flex;
  align-items: baseline;
  gap: 0.35rem;
  padding: 0.35rem 0.8rem;
  border-radius: 999px;
  border: 1px solid rgba(var(--v-theme-on-surface), 0.12);
  background: rgb(var(--v-theme-surface));
  font-size: 0.88rem;
  color: rgba(var(--v-theme-on-surface), 0.74);
}

.product-hero__spec-value {
  font-weight: 700;
  color: rgba(var(--v-theme-on-surface), 0.95);
}

.product-hero__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem 1.25rem;
}

.product-hero__compare-button {
  min-height: 44px;
  text-transform: none;
  letter-spacing: 0;
  font-weight: 700;
}

.product-hero__compare-button--active {
  background: rgba(var(--v-theme-primary), 0.14);
}

.product-hero__more-characteristics {
  min-height: 44px;
  padding: 0;
  border: 0;
  background: none;
  font: inherit;
  font-size: 0.95rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
  text-decoration: underline;
  cursor: pointer;
}

/* Below 960px one column: title, gallery, then the buy box before the
   verdict, so the price and its button stay in the first screen. */
@media (max-width: 959px) {
  .product-hero__layout {
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 1rem;
  }

  .product-hero__decision {
    display: contents;
  }

  .product-hero__heading {
    order: 1;
  }

  .product-hero__media {
    order: 2;
  }

  .product-hero__buy,
  .product-hero__variants {
    order: 3;
  }

  /* Before the variants of a phone, still after the gallery (GOU-5764). */
  .product-hero__variants ~ .product-hero__buy {
    order: 2;
  }

  .product-hero__verdict {
    order: 4;
  }

  .product-hero__alternative {
    order: 5;
  }

  .product-hero__specs {
    order: 6;
  }

  .product-hero__actions {
    order: 7;
  }

  /* The browser can paint before the whole hero has arrived. The blocks that
     come later in the HTML but higher on the screen would push the ones already
     shown (CLS 0.28, GOU-5927): the gallery waits for the end of the title, the
     other blocks for the actions, always rendered last. */
  .product-hero__media:not(
    :has(+ .product-hero__decision > .product-hero__heading + *)
  ),
  .product-hero__decision:not(:has(> .product-hero__actions))
    > :not(.product-hero__heading) {
    visibility: hidden;
  }
}
</style>
