<script setup lang="ts">
// Three figures of the "Vitrine" home page (GOU-5946). The counts are those of the French market: in another edition,
// or without the count, the panel opens on words, never on a zero (GOU-5208, GOU-5346).
import { computed } from 'vue'
import { homeVitrineObject } from '~/utils/home-vitrine-visuals'
import { DEFAULT_EDITION } from '~~/shared/utils/editions'
import { normalizeLocale } from '~~/shared/utils/localized-routes'

const props = defineProps<{
  partnersCount?: number
  openDataMillions?: number
  productsCount?: number
  impactScoreProductsCount?: number
  impactScoreCategoriesCount?: number
}>()

const { t, n, locale } = useI18n()
const localePath = useLocalePath()

/** Formatted counts, empty when there is nothing to say. */
const counts = computed(() => {
  const isFrenchMarket = normalizeLocale(locale.value) === DEFAULT_EDITION
  const format = (value: number | undefined) =>
    isFrenchMarket && value && value > 0 ? n(value) : ''
  return {
    rated: format(props.impactScoreProductsCount),
    categories: format(props.impactScoreCategoriesCount),
    partners: format(props.partnersCount),
    products: format(props.productsCount),
    openData: format(props.openDataMillions),
  }
})

const smartphone = homeVitrineObject('smartphones')
const television = homeVitrineObject('tv')
const airConditioner = homeVitrineObject('air-conditioner')
</script>

<template>
  <section class="vitrine-figures" aria-labelledby="home-figures-title">
    <h2 id="home-figures-title" class="d-sr-only">
      {{ t('home.promises.title') }}
    </h2>

    <div class="vitrine-figures__panel vitrine-figures__panel--impact">
      <div class="vitrine-figures__body">
        <h3 v-if="counts.rated">
          <strong>{{ counts.rated }}</strong>
          {{ t('home.vitrine.figures.impact.label') }}
        </h3>
        <h3 v-else class="vitrine-figures__words">
          {{ t('home.promises.titles.impact') }}
        </h3>
        <p>
          {{ t('home.promises.impact.lead') }}
          <i18n-t
            :keypath="
              counts.categories
                ? 'home.vitrine.figures.impact.coverage'
                : 'home.vitrine.figures.impact.coverageWithoutCount'
            "
            scope="global"
          >
            <template #link>
              <NuxtLink to="/impact-score">{{
                t('home.hero.impactHighlight.link')
              }}</NuxtLink>
            </template>
            <template #categories>
              <NuxtLink :to="localePath({ name: 'categories' })">{{
                t('home.vitrine.figures.impact.categories', {
                  count: counts.categories,
                })
              }}</NuxtLink>
            </template>
          </i18n-t>
        </p>
      </div>
      <img
        v-bind="smartphone"
        sizes="(min-width: 960px) 176px, 84px"
        alt=""
        loading="lazy"
        decoding="async"
        data-parallax="-0.05"
        data-parallax-drift
      />
    </div>

    <div class="vitrine-figures__panel vitrine-figures__panel--price">
      <div class="vitrine-figures__body">
        <h3 v-if="counts.partners">
          <strong>{{ counts.partners }}</strong>
          {{ ' ' }}
          <NuxtLink :to="localePath({ name: 'partners' })">{{
            t('home.vitrine.figures.price.label')
          }}</NuxtLink>
        </h3>
        <h3 v-else class="vitrine-figures__words">
          {{ t('home.promises.titles.price') }}
        </h3>
        <p>
          <template v-if="!counts.partners">
            {{ t('home.promises.price.withoutCounts.lead') }}
            <NuxtLink :to="localePath({ name: 'partners' })">{{
              t('home.promises.price.withoutCounts.partners')
            }}</NuxtLink>
            {{ ' ' }}
          </template>
          {{
            counts.products
              ? t('home.vitrine.figures.price.history', {
                  count: counts.products,
                })
              : t('home.promises.price.withoutCounts.timing')
          }}
        </p>
      </div>
      <img
        v-bind="television"
        sizes="(min-width: 960px) 290px, 104px"
        alt=""
        loading="lazy"
        decoding="async"
        data-parallax="-0.05"
        data-parallax-drift
      />
    </div>

    <div class="vitrine-figures__panel vitrine-figures__panel--ethics">
      <div class="vitrine-figures__body">
        <h3 v-if="counts.openData">
          <strong>{{
            t('home.vitrine.figures.ethics.count', { count: counts.openData })
          }}</strong>
          {{ ' ' }}
          <i18n-t keypath="home.vitrine.figures.ethics.label" scope="global">
            <template #link>
              <NuxtLink to="/opendata">{{
                t('home.vitrine.figures.ethics.openData')
              }}</NuxtLink>
            </template>
          </i18n-t>
        </h3>
        <h3 v-else class="vitrine-figures__words">
          {{ t('home.promises.titles.ethics') }}
        </h3>
        <p>
          <i18n-t keypath="home.vitrine.figures.ethics.code" scope="global">
            <template #link>
              <NuxtLink to="/opensource">{{
                t('home.vitrine.figures.ethics.openSource')
              }}</NuxtLink>
            </template>
          </i18n-t>
          {{ t('home.vitrine.figures.ethics.ranking') }}
          {{ t('home.promises.ethics.origin') }}
          {{ t('home.promises.ethics.privacy') }}
        </p>
      </div>
      <img
        v-bind="airConditioner"
        sizes="(min-width: 960px) 330px, 104px"
        alt=""
        loading="lazy"
        decoding="async"
        data-parallax="-0.05"
        data-parallax-drift
      />
    </div>
  </section>
</template>

<style scoped lang="sass">
// Exception of the home page to the charter (docs/design/echelles.md): vivid flats with slanted edges. The flat is the
// background of the text itself, so that its contrast is measured against it; the product overhangs from outside.
.vitrine-figures
  display: grid
  grid-template-columns: minmax(0, 1fr)
  margin-top: 30px

  &__panel
    position: relative

    // Each panel covers the whole slant of the one before: the page never shows between them.
    & + &
      margin-top: -20px

    img
      position: absolute
      top: 14px
      right: 16px
      width: 104px
      height: auto
      filter: drop-shadow(0 24px 20px rgba(var(--v-theme-shadow-primary-600), 0.35))

    &--impact
      --flat: var(--v-theme-gradient-start)
      --shape: polygon(0 24px, 100% 0, 100% calc(100% - 18px), 0 100%)

      img
        width: 84px

    &--price
      --flat: var(--v-theme-gradient-end)
      --shape: polygon(0 18px, 100% 0, 100% 100%, 0 calc(100% - 18px))

    &--ethics
      --flat: var(--v-theme-brand-ink)
      --ink: var(--v-theme-text-on-inverse)
      --shape: polygon(0 0, 100% 18px, 100% 100%, 0 100%)

  &__body
    height: 100%
    padding: 64px var(--home-vitrine-gutter, 20px) 60px
    background: rgb(var(--flat))
    color: rgb(var(--ink, var(--v-theme-text-on-gradient)))
    clip-path: var(--shape)

    h3
      margin: 0 0 14px
      font-size: 26px
      font-weight: 700
      line-height: 1.15
      letter-spacing: -0.01em
      text-wrap: balance

      strong
        display: block
        margin-bottom: 10px
        font-size: clamp(56px, 6.4vw, 96px)
        line-height: 0.95
        letter-spacing: -0.04em

    p
      margin: 0
      font-size: 17px
      line-height: 1.5

    a
      color: inherit
      text-decoration: underline

      &:focus-visible
        outline-color: currentcolor

    // Words in place of a count. On a phone, they stay beside the product.
    h3.vitrine-figures__words
      padding-inline-end: 110px
      font-size: clamp(23px, 7.2vw, 30px)

@media (min-width: 960px)
  .vitrine-figures
    --edge: max(var(--home-vitrine-gutter, 20px), (100vw - var(--home-vitrine-width, 1240px)) / 2)
    grid-template-columns: 1.15fr 1fr 1.1fr
    margin-top: 150px

    &__panel
      & + &
        margin-top: 0

      & + &--price
        margin-top: -46px

      &--impact
        --shape: polygon(0 12%, 100% 0, calc(100% - 34px) 100%, 0 92%)

        img
          top: -72px
          right: 6px
          width: min(176px, 48%)

      &--price
        --shape: polygon(34px 0, 100% 10%, calc(100% - 34px) 94%, 0 100%)

        img
          top: -104px
          right: auto
          left: 70px
          width: min(290px, 72%)

      &--ethics
        --shape: polygon(34px 9%, 100% 0, 100% 100%, 0 94%)

        img
          top: 20px
          right: min(60px, 12%)
          width: min(330px, 72%)

    &__body
      padding: 210px 48px 120px

      p
        max-width: 36ch

      h3.vitrine-figures__words
        padding-inline-end: 0
        font-size: clamp(28px, 2.7vw, 38px)

    // 4 px under the next panel: no line of the page shows between the two slanted edges.
    &__panel:not(:last-child) &__body
      margin-inline-end: -38px
      padding-inline-end: 64px

    &__panel--impact &__body
      padding-inline-start: var(--edge)

    &__panel--ethics &__body
      padding-inline-end: var(--edge)
</style>
