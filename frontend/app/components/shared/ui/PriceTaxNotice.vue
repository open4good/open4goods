<template>
  <p v-if="isShown" class="price-tax-notice text-body-small">
    {{ t('product.price.taxNotice') }}
  </p>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { normalizeLocale } from '~~/shared/utils/localized-routes'

/** What the shown prices include, on the de-AT edition only (GOU-5304). The place that shows it gives the colour. */
const { t, locale } = useI18n()

const isShown = computed(() => normalizeLocale(locale.value) === 'de-AT')
</script>
