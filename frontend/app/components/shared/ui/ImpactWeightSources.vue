<template>
  <span v-if="links.length">
    {{ t('components.impactScore.v3.why.source') }}
    <template v-for="(source, index) in links" :key="index">
      <template v-if="index">, </template>
      <a
        v-if="source.url"
        :href="source.url"
        target="_blank"
        rel="noopener noreferrer"
        >{{ source.title || source.url }}</a
      >
      <template v-else>{{ source.title }}</template>
    </template>
  </span>
  <span v-else-if="sources">
    {{ t('components.impactScore.v3.why.noSource') }}
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ImpactScoreCriterionConfigDto } from '~~/shared/api-client'

/** Sources of the reason of a weight in version 3 (GOU-5826); null when the weight has no reason to source. */
const props = defineProps<{
  sources: ImpactScoreCriterionConfigDto['sources'] | null
}>()

const { t } = useI18n()
const links = computed(() =>
  (props.sources ?? []).filter(({ title, url }) => title || url)
)
</script>

<style scoped>
a {
  color: rgb(var(--v-theme-text-link));
  text-decoration: underline;
}
</style>
