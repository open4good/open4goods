<template>
  <p v-if="guide" class="category-size-guide-link">
    <v-icon icon="mdi-ruler" size="small" class="mr-1" aria-hidden="true" />
    <NuxtLink :to="postLink" class="category-size-guide-link__anchor">
      {{ $t(`${guide.i18nPrefix}.categoryLink`) }}
    </NuxtLink>
  </p>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useLocalePath } from '#i18n'
import { resolveVerticalSizeGuide } from '~/constants/vertical-size-guide'
import { isRouteInEdition } from '~~/shared/utils/edition-indexing'
import { normalizeLocale } from '~~/shared/utils/localized-routes'

const props = defineProps<{ verticalId?: string | null }>()

const { locale } = useI18n()
const localePath = useLocalePath()
// The article is a blog post: no link in an edition without blog (GOU-5360).
const guide = computed(() =>
  isRouteInEdition('blog-slug', normalizeLocale(locale.value))
    ? resolveVerticalSizeGuide(props.verticalId)
    : null
)
const postLink = computed(() =>
  guide.value ? (localePath(guide.value.postPath) ?? guide.value.postPath) : ''
)
</script>
