<template>
  <v-tooltip :text="tooltip" location="top" open-delay="150">
    <template #activator="{ props: tooltipProps }">
      <v-btn
        v-bind="tooltipProps"
        class="compare-toggle-button"
        :class="[
          `compare-toggle-button--variant-${variant}`,
          `compare-toggle-button--size-${size}`,
          `compare-toggle-button--appearance-${appearance}`,
          {
            'compare-toggle-button--active': isSelected,
            'compare-toggle-button--inactive': !isSelected,
          },
        ]"
        :variant="buttonVariant"
        :color="buttonColor"
        :aria-pressed="isSelected"
        :aria-label="ariaLabel"
        :title="tooltip"
        :disabled="isDisabled"
        :loading="loading"
        data-test="product-compare-toggle"
        @click.stop.prevent="toggle"
      >
        <template v-if="variant === 'icon-only'">
          <v-icon :icon="currentIcon" :size="iconSize" />
        </template>

        <template v-else>
          <v-icon :icon="currentIcon" start size="small" />
          <span class="compare-toggle-button__label">
            {{ buttonLabel }}
          </span>
        </template>
      </v-btn>
    </template>
  </v-tooltip>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { ProductCardDto, ProductDto } from '~~/shared/api-client'
import {
  MAX_COMPARE_ITEMS,
  useProductCompareStore,
  type CompareListBlockReason,
} from '~/stores/useProductCompareStore'
import { resolveProductShortName } from '~/utils/_product-title-resolver'

const props = withDefaults(
  defineProps<{
    product: ProductDto | ProductCardDto
    variant?: 'icon-only' | 'button-icon' | 'button-text'
    size?: 'compact' | 'comfortable' | 'large'
    icon?: string
    appearance?: 'default' | 'plain'
  }>(),
  {
    variant: 'icon-only',
    size: 'comfortable',
    icon: 'mdi-plus',
    appearance: 'default',
  }
)

const emit = defineEmits<{
  (event: 'toggled', product: ProductDto | ProductCardDto, selected: boolean): void
}>()

const { t, te, locale } = useI18n()
const compareStore = useProductCompareStore()
const loading = ref(false)

const isSelected = computed(() => compareStore.hasProduct(props.product))

const iconSize = computed(() => {
  switch (props.size) {
    case 'compact':
      return 20
    case 'large':
      return 28
    default:
      return 24
  }
})

const currentIcon = computed(() => {
  if (isSelected.value) return 'mdi-minus'
  return props.icon
})

const buttonVariant = computed(() => {
  if (props.appearance === 'plain') {
    return 'plain'
  }

  return props.variant === 'icon-only' ? 'flat' : 'elevated'
})

const buttonColor = computed(() => {
  if (props.variant === 'icon-only') return 'primary'
  return isSelected.value ? 'primary' : 'surface'
})

const buttonLabel = computed(() => {
  if (isSelected.value) {
    return props.variant === 'button-icon'
      ? t('products.compare.addedButtonShort')
      : t('products.compare.removeButtonFull')
  }
  return props.variant === 'button-icon'
    ? t('products.compare.addButtonShort')
    : t('products.compare.addButtonFull')
})

const productDisplayName = (product: ProductDto | ProductCardDto) =>
  resolveProductShortName(product, locale.value) ||
  t('category.products.untitledProduct')

const eligibility = computed(() => compareStore.canAddProduct(props.product))

const reasonMessage = (reason: CompareListBlockReason | undefined) => {
  switch (reason) {
    case 'limit-reached':
      return t('products.compare.limitReached', {
        count: MAX_COMPARE_ITEMS,
      })
    case 'vertical-mismatch':
      return t('products.compare.differentCategory')
    case 'missing-identifier':
      return t('products.compare.missingIdentifier')
    default:
      return null
  }
}

const tooltip = computed(() => {
  if (isSelected.value) {
    return t('products.compare.removeFromList')
  }

  if (!eligibility.value.success) {
    return (
      reasonMessage(eligibility.value.reason) ?? t('products.compare.addToList')
    )
  }

  return t('products.compare.addToList')
})

const ariaLabel = computed(() => {
  if (isSelected.value) {
    if (te('products.compare.removeSingle')) {
      return t('products.compare.removeSingle', {
        name: productDisplayName(props.product),
      })
    }
    return t('products.compare.removeFromList')
  }

  return (
    reasonMessage(eligibility.value.reason) ?? t('products.compare.addToList')
  )
})

const isDisabled = computed(() => {
  if (isSelected.value) return false
  return !eligibility.value.success
})

const toggle = async () => {
  if (isDisabled.value && !isSelected.value) return

  loading.value = true
  // Simulate small delay for better UX on button variants
  if (props.variant !== 'icon-only') {
    await new Promise(resolve => setTimeout(resolve, 150))
  }

  compareStore.toggleProduct(props.product)
  emit('toggled', props.product, isSelected.value)
  loading.value = false
}
</script>

<style scoped lang="sass">
.compare-toggle-button
  transition: all 0.2s ease
  text-transform: none
  letter-spacing: 0
  font-weight: 600

  /* Icon only variant - Circular */
  &--variant-icon-only
    border-radius: 50%
    min-width: 0
    padding: 0
    box-shadow: 0 4px 12px rgba(21, 46, 73, 0.12)
    background-color: rgb(var(--v-theme-surface-alt)) !important
    color: rgb(var(--v-theme-on-surface)) !important
    border: 2px solid rgba(var(--v-theme-on-surface), 0.7)

    &:hover
      transform: translateY(-2px)
      box-shadow: 0 8px 16px rgba(21, 46, 73, 0.16)

    &.compare-toggle-button--active
      background-color: rgb(var(--v-theme-primary)) !important
      color: rgb(var(--v-theme-on-primary)) !important
      border-color: rgb(var(--v-theme-on-primary))
      box-shadow: none

  &--appearance-plain
    box-shadow: none
    background-color: transparent !important

    &:hover
      background-color: rgba(var(--v-theme-surface-default), 0.08)

  /* Size adjustments for Icon Only */
  &--variant-icon-only.compare-toggle-button--size-compact
    width: 2.5rem
    height: 2.5rem

  &--variant-icon-only.compare-toggle-button--size-comfortable
    width: 3.125rem
    height: 3.125rem

  &--variant-icon-only.compare-toggle-button--size-large
    width: 3.75rem
    height: 3.75rem



  /* Button variants */
  &--variant-button-icon,
  &--variant-button-text
    border-radius: 99px
    box-shadow: 0 2px 8px rgba(0,0,0, 0.08)

    &.compare-toggle-button--inactive
      background-color: rgb(var(--v-theme-surface-alt)) !important
      color: rgb(var(--v-theme-on-surface)) !important
      border: 2px solid rgba(var(--v-theme-on-surface), 0.7)

    &:hover
      box-shadow: 0 4px 12px rgba(0,0,0, 0.12)

    &.compare-toggle-button--active
      background-color: rgb(var(--v-theme-primary)) !important
      color: rgb(var(--v-theme-on-primary)) !important

  &--inactive
    opacity: 1

  // DA v1 (GOU-3893): the plain variant dims the selected button to 62 %: its label falls to 2.7:1.
  :is(.v-theme--nudger-v1, .v-theme--dark-v1) &--active.v-btn--variant-plain
    opacity: 1

  &:disabled
    opacity: 0.45
    border-style: dashed
    cursor: not-allowed
    box-shadow: none !important
    transform: none !important
</style>
