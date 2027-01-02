<script setup lang="ts">
// Blog of the "Vitrine" home page (GOU-5948): one large article, then two small ones. The page gives the articles.
import SectionReveal from '~/components/shared/ui/SectionReveal.vue'

interface BlogItem {
  title?: string | null
  formattedDate?: string
  createdMs?: number | null
  image?: string | null
  link: string
  hasImage: boolean
}

defineProps<{
  loading: boolean
  items: readonly BlogItem[]
}>()

const { t } = useI18n()
const localePath = useLocalePath()

// Widths of the styles below. The first article is the large one.
const imageSizes = (index: number) =>
  index === 0 ? '100vw sm:55vw lg:600px' : '200px lg:360px'

const isoDay = (time: number) => new Date(time).toISOString().slice(0, 10)
</script>

<template>
  <section class="vitrine-blog" aria-labelledby="home-blog-title">
    <SectionReveal class="vitrine-blog__inner" transition="slide-x">
      <div class="d-flex flex-wrap align-baseline justify-space-between ga-4">
        <h2 id="home-blog-title" class="vitrine-blog__title">
          {{ t('home.blog.title') }}
        </h2>
        <NuxtLink class="vitrine-blog__all" :to="localePath({ name: 'blog' })">
          {{ t('home.blog.cta') }}
        </NuxtLink>
      </div>

      <ul
        v-if="items.length"
        class="vitrine-blog__list"
        :class="`vitrine-blog__list--${Math.min(items.length, 3)}`"
      >
        <li v-for="(article, index) in items" :key="article.link">
          <NuxtLink :to="article.link" class="vitrine-blog__card">
            <div class="vitrine-blog__media">
              <NuxtImg
                v-if="article.hasImage"
                :src="article.image ?? undefined"
                alt=""
                width="800"
                height="450"
                :sizes="imageSizes(index)"
                format="webp"
                loading="lazy"
                decoding="async"
              />
              <v-icon v-else icon="mdi-post-outline" size="48" />
            </div>
            <div class="vitrine-blog__text">
              <time
                v-if="article.createdMs && article.formattedDate"
                class="vitrine-blog__date"
                :datetime="isoDay(article.createdMs)"
                >{{ article.formattedDate }}</time
              >
              <h3 class="vitrine-blog__name">{{ article.title }}</h3>
            </div>
          </NuxtLink>
        </li>
      </ul>
      <div
        v-else-if="loading"
        class="vitrine-blog__loading d-flex justify-center"
        aria-busy="true"
      >
        <v-progress-circular indeterminate size="48" aria-hidden="true" />
      </div>
      <p v-else class="vitrine-blog__empty mt-4">
        {{ t('home.blog.emptyState') }}
      </p>
    </SectionReveal>
  </section>
</template>

<style scoped lang="sass">
// Exception of the home page to the charter (docs/design/echelles.md): title sizes.
.vitrine-blog
  padding: 40px var(--home-vitrine-gutter, 20px) 50px

  &__inner
    max-width: var(--home-vitrine-width, 1240px)
    margin-inline: auto

  &__title
    margin: 0
    font-size: clamp(32px, 4.4vw, 60px)
    font-weight: 700
    line-height: 1.05
    letter-spacing: -0.02em
    text-wrap: balance

  &__all
    padding-block: 10px
    color: rgb(var(--v-theme-text-link))
    font-weight: 700

  &__loading
    padding-block: 180px

  &__list
    display: grid
    gap: 14px
    margin: var(--space-16) 0 0
    padding: 0
    list-style: none

    li
      min-width: 0

  &__card
    display: grid
    overflow: hidden
    border: 1px solid rgb(var(--v-theme-border-subtle))
    border-radius: var(--radius-card, 16px)
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-primary))
    text-decoration: none
    transition: box-shadow var(--duration-medium) var(--ease-standard)

    &:hover
      box-shadow: var(--shadow-2)

  &__media
    position: relative
    display: grid
    place-items: center
    aspect-ratio: 16 / 9
    background: rgb(var(--v-theme-surface-band))
    color: rgb(var(--v-theme-text-accent))

    img
      position: absolute
      inset: 0
      width: 100%
      height: 100%
      object-fit: cover

  &__text
    min-width: 0
    padding: 20px 22px 26px

  &__date
    color: rgb(var(--v-theme-text-secondary))
    font-size: 15px

  &__name
    margin: 6px 0 0
    font-size: 22px
    font-weight: 700
    line-height: 1.2
    letter-spacing: -0.01em
    overflow-wrap: break-word
    text-wrap: balance

// The small articles: image beside the text, whole. Cut, the figure of a cover lost its sign or its first digits
// (GOU-5949).
@media (max-width: 959.98px)
  .vitrine-blog li:nth-child(n + 2)
    .vitrine-blog__card
      grid-template-columns: 120px minmax(0, 1fr)
      align-items: center
      padding-left: 12px

    .vitrine-blog__media
      margin-block: 12px
      overflow: hidden
      border-radius: var(--radius-control, 8px)

    .vitrine-blog__text
      padding: 12px 14px

    .vitrine-blog__name
      font-size: 17px

@media (min-width: 600px) and (max-width: 959.98px)
  .vitrine-blog li:first-child .vitrine-blog__card
    grid-template-columns: 1.2fr 1fr
    align-items: center

@media (min-width: 960px)
  .vitrine-blog
    padding-block: 80px 90px

    &__list
      align-items: start
      gap: 28px
      margin-top: 36px

      &--2
        grid-template-columns: 1.5fr 1fr

      &--3
        grid-template-columns: 1.5fr 1fr 1fr

      // A single article: its image beside its text, over the whole column.
      &--1 .vitrine-blog__card
        grid-template-columns: 1.2fr 1fr
        align-items: center

    &__name
      font-size: 21px

    li:first-child &__name
      font-size: 30px
</style>
