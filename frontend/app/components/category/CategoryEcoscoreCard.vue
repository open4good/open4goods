<template>
  <CtaCard
    v-if="ecoscoreUrl"
    :to="ecoscoreUrl"
    icon="mdi-leaf"
    :title="t('category.filters.ecoscore.title')"
    :subtitle="
      t('category.filters.ecoscore.cta', { category: normalizedCategoryName })
    "
    :aria-label="t('category.filters.ecoscore.ariaLabel')"
    data-test="category-ecoscore-card"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import CtaCard from '~/components/shared/CtaCard.vue'
import { nameInSentence } from '~/utils/_name-in-sentence'
import { resolveEcoscorePath } from '~~/shared/utils/localized-routes'

const props = defineProps<{
  verticalHomeUrl?: string | null
  categoryName?: string | null
}>()

const { t, locale } = useI18n()

const normalizedCategoryName = computed(() =>
  nameInSentence(props.categoryName ?? '', locale.value)
)

const ecoscoreUrl = computed(() =>
  resolveEcoscorePath(props.verticalHomeUrl, locale.value)
)
</script>
