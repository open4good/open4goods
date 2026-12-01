<template>
  <NuxtPicture
    v-if="optimized"
    class="content-prose-img"
    :src="src"
    :width="width"
    :height="height"
    format="avif,webp"
    sizes="100vw md:768px"
    :alt="altText"
    loading="lazy"
    decoding="async"
    :img-attrs="{ class: 'content-prose-img__img' }"
  />
  <img
    v-else
    class="content-prose-img__img"
    :src="src"
    :width="width"
    :height="height"
    :alt="altText"
    loading="lazy"
    decoding="async"
  />
</template>

<script setup lang="ts">
/**
 * Image of a blog article or a buying guide (`img` entry of createContentComponents, GOU-3379),
 * also drawn by <ContentFigure>. `width` and `height` are read from the file at build time
 * (config/content-image-dimensions.ts): the space is reserved before the image loads. Local raster
 * images go through IPX in AVIF and WebP; other ones are rendered as written. `decorative`
 * (`![](a.png){decorative}`) forces an empty alt.
 */
const props = defineProps<{
  src?: string
  alt?: string
  width?: string | number
  height?: string | number
  decorative?: boolean
}>()

const RASTER = /\.(png|jpe?g|webp|avif)$/i

const optimized = computed(() => {
  const path = props.src?.split(/[?#]/)[0] ?? ''
  return path.startsWith('/') && !path.startsWith('//') && RASTER.test(path)
})

const altText = computed(() => (props.decorative ? '' : (props.alt ?? '')))
</script>

<style scoped lang="sass">
.content-prose-img
  display: block

.content-prose-img__img,
.content-prose-img :deep(.content-prose-img__img)
  display: block
  max-width: 100%
  height: auto
</style>
