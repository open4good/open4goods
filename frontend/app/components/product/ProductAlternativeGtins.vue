<template>
  <p
    v-if="list.length"
    class="product-alternative-gtins text-body-2 mb-0"
    data-testid="product-alternative-gtins"
  >
    {{ t('product.alternativeGtins.label', { gtins: list.join(', ') }) }}
  </p>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { PropType } from 'vue'
import { useI18n } from 'vue-i18n'

/**
 * Other GTINs of the same product, shown on its master page so that the
 * searches by EAN still find it once the duplicate pages point their
 * canonical to the master page (SEO lot I.7, GOU-2733). Rendered in the
 * server HTML, nothing without GTIN.
 */
const props = defineProps({
  gtins: {
    type: Array as PropType<ReadonlyArray<string> | null | undefined>,
    default: () => [],
  },
})

const { t } = useI18n()

const list = computed(() =>
  (props.gtins ?? []).map(gtin => gtin.trim()).filter(gtin => gtin.length > 0)
)
</script>

<style scoped>
.product-alternative-gtins {
  color: rgb(var(--v-theme-text-neutral-secondary));
}
</style>
