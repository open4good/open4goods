<template>
  <section
    v-if="guides.length"
    class="home-crawl-links"
    data-testid="home-crawl-links"
  >
    <v-container fluid class="max_large mx-auto px-4 py-8">
      <h2 class="text-title-large mb-4">{{ t('home.crawlLinks.title') }}</h2>

      <ul class="home-crawl-links__list">
        <li v-for="guide in guides" :key="guide.href">
          <NuxtLink :to="guide.href">{{ guide.label }}</NuxtLink>
        </li>
      </ul>
    </v-container>
  </section>
</template>

<script setup lang="ts">
import { humanizeSlug } from '~/utils/_product-title'
import { useVerticalsLinks } from '~/composables/categories/useVerticalsLinks'

// Enough for every published guide (11 in Dec. 2026): a new guide must not drop out (GOU-4454).
const MAX_GUIDES = 16

const { t, locale } = useI18n()
const verticals = await useVerticalsLinks()

// One guide per vertical in turn, so the first verticals do not take every slot (GOU-4454).
const guides = computed(() => {
  const perVertical = verticals.value.map(vertical =>
    vertical.guides.map(guide => ({
      href: guide.href,
      label: `${vertical.title} : ${humanizeSlug(guide.slug, locale.value) || guide.slug}`,
    }))
  )
  const rounds = Math.max(0, ...perVertical.map(list => list.length))
  return Array.from({ length: rounds }, (_, round) =>
    perVertical.flatMap(list => list.slice(round, round + 1))
  )
    .flat()
    .slice(0, MAX_GUIDES)
})
</script>

<style scoped lang="sass">
.home-crawl-links__list
  list-style: none
  margin: 0
  padding: 0

  li
    padding-block: var(--space-4)
</style>
