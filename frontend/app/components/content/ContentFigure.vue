<template>
  <figure v-if="src" class="content-figure">
    <ContentProseImg
      :src="src"
      :alt="alt"
      :width="width"
      :height="height"
      :decorative="decorative"
    />
    <figcaption v-if="caption || credit" class="content-figure__caption">
      <span v-if="caption">{{ caption }}</span>
      <span v-if="credit" class="content-figure__credit">
        {{ t('docs.figure.credit', { credit }) }}
      </span>
    </figcaption>
  </figure>
</template>

<script setup lang="ts">
/**
 * `::figure{src alt caption credit}` of a blog article or a buying guide (GOU-3379, syntax in
 * docs/markdown-mapping.md): the image, its caption and its credit or licence.
 */
import ContentProseImg from '~/components/content/ContentProseImg.vue'

defineProps<{
  src?: string
  alt?: string
  caption?: string
  credit?: string
  width?: string | number
  height?: string | number
  decorative?: boolean
}>()

const { t } = useI18n()
</script>

<style scoped lang="sass">
.content-figure
  margin: 2rem 0

.content-figure__caption
  display: flex
  flex-direction: column
  gap: 0.25rem
  margin-top: 0.5rem
  font-size: 0.875rem
  color: rgb(var(--v-theme-text-neutral-secondary))

.content-figure__credit
  color: rgb(var(--v-theme-text-neutral-soft))
</style>
