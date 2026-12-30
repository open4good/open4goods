<template>
  <v-btn
    v-if="icon"
    :to="contactLocation"
    rel="nofollow"
    icon
    variant="text"
    size="small"
    color="text-text-secondary"
    :title="t('product.price.report.label')"
    :aria-label="ariaLabel"
    data-test="offer-report"
  >
    <v-icon :icon="mdiFlagOutline" />
  </v-btn>
  <NuxtLink
    v-else
    :to="contactLocation"
    rel="nofollow"
    :prefetch="false"
    class="product-offer-report"
    :aria-label="ariaLabel"
    :data-test="sheet ? 'sheet-report' : 'offer-report'"
  >
    {{
      sheet
        ? t('product.attributes.report.label')
        : t('product.price.report.label')
    }}
  </NuxtLink>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { mdiFlagOutline } from '@mdi/js'
import { normalizeGtin } from '~/utils/_gtin-barcode'

/**
 * Link to the contact form, prefilled with the product and the merchant of an offer, or with the product page when
 * `sheet` is given. The two subjects differ: the messages are counted by subject (GOU-5600).
 */
const props = defineProps<{
  gtin?: string | number | null
  merchant?: string | null
  /** Icon button, for the offers table. */
  icon?: boolean
  /** Reports the data of the product page instead of an offer. */
  sheet?: { name: string; url: string } | null
}>()

const { t } = useI18n()
const localePath = useLocalePath()

const params = computed(() => ({
  // The API sends the GTIN as a number: restore the leading zeros (GOU-4131).
  gtin: normalizeGtin(props.gtin)?.digits ?? String(props.gtin ?? ''),
  merchant:
    props.merchant ?? t('product.hero.alternativeOffers.unknownMerchant'),
}))
// The visible label is enough for the product page: it has a single link.
const ariaLabel = computed(() =>
  props.sheet ? undefined : t('product.price.report.aria', params.value)
)
const prefill = computed(() => {
  if (props.sheet) {
    const sheetParams = { gtin: params.value.gtin, ...props.sheet }
    return {
      subject: t('product.attributes.report.subject', sheetParams),
      message: t('product.attributes.report.message', sheetParams),
    }
  }

  return {
    subject: t('product.price.report.subject', params.value),
    message: t('product.price.report.message', params.value),
  }
})
const contactLocation = computed(() =>
  localePath({ name: 'contact', query: prefill.value })
)
</script>

<style scoped>
.product-offer-report {
  display: inline-flex;
  align-items: center;
  min-height: 24px;
  font-size: 0.8rem;
  color: rgb(var(--v-theme-text-secondary));
  text-decoration: underline;
}
</style>
