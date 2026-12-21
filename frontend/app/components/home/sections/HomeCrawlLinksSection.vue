<template>
  <section
    v-if="groups.length"
    class="home-crawl-links"
    aria-labelledby="home-crawl-links-title"
    data-testid="home-crawl-links"
  >
    <v-container fluid class="home-section__container py-8">
      <div class="home-section__inner">
        <h2 id="home-crawl-links-title" class="text-headline-small mt-0 mb-4">
          {{ t('home.crawlLinks.title') }}
        </h2>

        <div class="home-crawl-links__groups">
          <div v-for="group in groups" :key="group.id">
            <h3 class="home-crawl-links__header text-title-large">
              <v-icon :icon="group.icon" size="24" aria-hidden="true" />
              {{ group.title }}
            </h3>
            <ul class="home-crawl-links__list">
              <li v-for="guide in group.guides" :key="guide.href">
                <NuxtLink :to="guide.href">{{ guide.label }}</NuxtLink>
              </li>
            </ul>
          </div>
        </div>
      </div>
    </v-container>
  </section>
</template>

<script setup lang="ts">
import { humanizeSlug } from '~/utils/_product-title'
import { useVerticalsLinks } from '~/composables/categories/useVerticalsLinks'

const { t, locale } = useI18n()
const verticals = await useVerticalsLinks()

// Every published guide, without a cap: one list per category that has guides (GOU-4454, GOU-4729).
const groups = computed(() =>
  verticals.value
    .filter(vertical => vertical.guides.length)
    .map(vertical => ({
      id: vertical.id,
      title: vertical.title,
      icon: vertical.icon || 'mdi-shape-outline',
      guides: vertical.guides.map(({ slug, title, href }) => ({
        href,
        label: title || humanizeSlug(slug, locale.value) || slug,
      })),
    }))
)
</script>

<style scoped lang="sass">
// Same edges as the other sections of the home page.
.home-section__container
  padding-inline: clamp(1.5rem, 5vw, 4rem)

.home-section__inner
  max-width: 1180px
  margin: 0 auto

.home-crawl-links
  color: rgb(var(--v-theme-text-primary))

  &__groups
    display: grid
    grid-template-columns: repeat(auto-fill, minmax(min(100%, 300px), 1fr))
    gap: var(--space-24)

  // Section header of the category lists: icon, title, rule under them.
  &__header
    display: flex
    align-items: center
    gap: var(--space-8)
    margin: 0
    padding-block: var(--space-8)
    border-bottom: 1px solid rgb(var(--v-theme-border-subtle))

    .v-icon
      color: rgb(var(--v-theme-text-accent))

  &__list
    margin: 0
    padding: var(--space-8) 0 0
    list-style: none

    a
      display: inline-block
      padding-block: var(--space-4)
      color: rgb(var(--v-theme-text-link))
      text-underline-offset: 2px
      text-wrap: pretty

      &:focus-visible
        outline: 2px solid rgb(var(--v-theme-focus-ring))
        outline-offset: 2px
</style>
