<script setup lang="ts">
// Banner of the "Vitrine" home page (GOU-5944): slogan, one sentence and search on a slanted gradient, three products,
// then one tile per rated category. Everything is in the server HTML, the links of the categories included.
import { computed, type DeepReadonly } from 'vue'
import SearchSuggestField from '~/components/search/SearchSuggestField.vue'
import CategoryIllustratedGrid from '~/components/shared/navigation/CategoryIllustratedGrid.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import {
  hasHomeVitrineVisual,
  homeVitrineImage,
  homeVitrineObject,
} from '~/utils/home-vitrine-visuals'
import { isRatedVertical } from '~/utils/rated-verticals'
import type { VerticalConfigDto } from '~~/shared/api-client'

const props = defineProps<{
  minSuggestionQueryLength: number
  verticals: readonly DeepReadonly<VerticalConfigDto>[]
}>()

const searchQuery = defineModel<string>('searchQuery', { required: true })

const emit = defineEmits<{
  submit: []
  'select-category': [payload: CategorySuggestionItem]
  'select-product': [payload: ProductSuggestionItem]
}>()

const { t } = useI18n()

// Shown from 960 px on only (GOU-5948). `sizes` follow the widths of the cluster in the styles below. The television is
// the largest element of the page: the two others let it load first (GOU-5949).
const products = [
  {
    name: 'television',
    image: homeVitrineObject('tv'),
    sizes: 'min(28.5vw, 410px, 45.5vh)',
    speed: -0.06,
    priority: 'high',
  },
  {
    name: 'washing-machine',
    image: homeVitrineObject('washing-machine'),
    sizes: 'min(25.9vw, 372px, 41.3vh)',
    speed: -0.2,
    priority: 'low',
  },
  {
    name: 'smartphone',
    image: homeVitrineObject('smartphones'),
    sizes: 'min(12.4vw, 178px, 19.8vh)',
    speed: -0.42,
    priority: 'low',
  },
] as const

// What a smaller screen loads in their place: nothing. Hidden alone, they would still be downloaded.
const NO_IMAGE =
  'data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw=='

const tileCutout = (id: string | undefined) =>
  hasHomeVitrineVisual(id) ? homeVitrineImage(id, 'tile') : undefined

// A long German name takes two lines in a tile, cut between its words: "Weinkühl-schränke" (GOU-5949).
const GERMAN_COMPOUND = /(\p{L}{4})(schränke|maschinen|spüler|geräte)$/u
const tiles = computed(() =>
  props.verticals.filter(isRatedVertical).map(vertical => ({
    ...vertical,
    verticalHomeTitle: vertical.verticalHomeTitle?.replace(
      GERMAN_COMPOUND,
      '$1\u00AD$2'
    ),
  }))
)
</script>

<template>
  <section
    class="home-banner vitrine-banner"
    aria-labelledby="home-banner-title"
    data-testid="home-banner"
  >
    <div class="vitrine-banner__backdrop" aria-hidden="true" />
    <div
      class="vitrine-banner__band"
      data-parallax-scroll="0.18"
      aria-hidden="true"
    />

    <div class="vitrine-banner__inner">
      <div class="vitrine-banner__text">
        <h1 id="home-banner-title" class="vitrine-banner__title">
          {{ t('home.hero.title') }}
        </h1>
        <p class="vitrine-banner__subtitle">
          {{ t('home.banner.subtitle') }}
        </p>

        <form
          class="vitrine-banner__search"
          role="search"
          @submit.prevent="emit('submit')"
        >
          <SearchSuggestField
            v-model="searchQuery"
            :label="t('pwa.landing.search.label')"
            :placeholder="t('pwa.landing.search.placeholder')"
            :aria-label="t('pwa.landing.search.ariaLabel')"
            :min-chars="minSuggestionQueryLength"
            :voice-desktop="true"
            :scan-search-mobile="true"
            @submit="emit('submit')"
            @select-category="emit('select-category', $event)"
            @select-product="emit('select-product', $event)"
          >
            <!-- VField cancels a click whose target is not the focused element (GOU-4146): .stop keeps it away. -->
            <template #append-inner>
              <v-btn
                class="vitrine-banner__submit"
                icon="mdi-arrow-right"
                variant="flat"
                size="44"
                type="submit"
                :aria-label="t('home.cta.searchSubmit')"
                @click.stop
              />
            </template>
          </SearchSuggestField>
        </form>
      </div>

      <!-- In the first screen: never lazy. The largest of them is the largest element of the page. -->
      <div class="vitrine-banner__cluster" aria-hidden="true">
        <picture v-for="product in products" :key="product.name">
          <source
            media="(min-width: 960px)"
            :srcset="product.image.srcset"
            :sizes="product.sizes"
          />
          <img
            :class="`vitrine-banner__${product.name}`"
            :src="NO_IMAGE"
            :width="product.image.width"
            :height="product.image.height"
            alt=""
            :fetchpriority="product.priority"
            :data-parallax-scroll="product.speed"
          />
        </picture>
      </div>

      <CategoryIllustratedGrid
        v-if="tiles.length"
        class="vitrine-banner__categories"
        :verticals="tiles"
        :aria-label="t('home.banner.categoriesTitle')"
        :cutout-of="tileCutout"
      />
    </div>
  </section>
</template>

<style scoped lang="sass">
// Exception of the home page to the charter (docs/design/echelles.md): slanted shapes, shadows at rest, title sizes.
.vitrine-banner
  // Mobile values, then those from 960 px.
  --banner-slant: 150px
  --tile-media: 58px
  --tile-overhang: 18px
  position: relative
  isolation: isolate
  // Runs under the rounded corners of the app bar.
  margin-top: calc(-1 * var(--app-bar-radius))
  padding: var(--app-bar-radius) var(--home-vitrine-gutter, 20px) 0
  color: rgb(var(--v-theme-text-on-gradient))

  &__backdrop,
  &__band
    position: absolute
    inset: 0 0 var(--banner-slant)
    z-index: -1

  &__backdrop
    background: linear-gradient(115deg, rgb(var(--v-theme-gradient-start)), rgb(var(--v-theme-gradient-end)))
    clip-path: polygon(0 0, 100% 0, 100% 74%, 0 100%)

  &__band
    background: rgba(var(--v-theme-gradient-start), 0.55)
    clip-path: polygon(58% 0, 78% 0, 52% 100%, 32% 100%)

  &__inner
    position: relative
    display: flex
    flex-direction: column
    max-width: var(--home-vitrine-width, 1240px)
    margin-inline: auto

  &__text
    position: relative
    z-index: 2
    padding-top: var(--space-24)

  &__title
    margin: 0
    font-size: clamp(30px, 9.2vw, 46px)
    font-weight: 700
    line-height: 1.05
    letter-spacing: -0.02em
    text-wrap: balance

  &__subtitle
    max-width: 32ch
    margin: var(--space-8) 0 var(--space-16)
    font-size: 17px
    line-height: 1.5

  &__search
    max-width: 600px
    border-radius: var(--radius-card, 16px)
    box-shadow: var(--shadow-3)

    :deep(.v-field)
      --v-field-padding-start: var(--space-12)
      --v-field-padding-end: var(--space-4)
      --v-input-control-height: 54px
      align-items: center
      background: rgb(var(--v-theme-surface-card))
      box-shadow: none

    :deep(.v-field__append-inner)
      gap: 0

    // The voice, scan and submit buttons leave little room on a phone: without the decorative magnifier, the label
    // and the placeholder are whole from 390 px. The typed text stays at 16 px (no zoom on iOS).
    :deep(.v-field__prepend-inner)
      display: none

    :deep(.v-field__input)
      padding-inline: 2px 0

    :deep(.v-field__input::placeholder)
      font-size: 12px
      letter-spacing: 0

    // Vuetify fades the label and the placeholder under AA: full opacity in text.secondary, as in PageBanner.
    :deep(.v-field-label),
    :deep(.v-field--active input::placeholder)
      color: rgb(var(--v-theme-text-secondary))
      opacity: 1

    :deep(.v-field-label)
      margin-inline-start: 2px
      font-size: clamp(14px, 4vw, 16px)

  &__submit
    border-radius: var(--radius-control, 8px)
    background: rgb(var(--v-theme-gradient-start))
    color: rgb(var(--v-theme-text-on-gradient))

  // On a phone or a tablet, the categories follow the search (GOU-5948).
  &__cluster
    display: none

  &__categories
    position: relative
    z-index: 1
    margin-top: 40px

    :deep(.category-illustrated-grid__list)
      gap: calc(var(--tile-overhang) + var(--space-16)) 10px

    :deep(.category-illustrated-grid__card)
      gap: var(--space-4)
      padding: 0 2px var(--space-8)
      border: 0
      box-shadow: var(--shadow-3)

      &:hover .category-illustrated-grid__cutout
        transform: translateY(-10px) scale(1.06)

    // The bottom of every product is on the same line. Its top overhangs the tile.
    :deep(.category-illustrated-grid__media)
      display: flex
      align-items: flex-end
      justify-content: center
      flex: none
      width: 100%
      height: calc(var(--tile-media) - var(--tile-overhang))

      .v-icon
        margin-block: auto

      img
        width: auto
        max-height: 100%

    :deep(.category-illustrated-grid__media .category-illustrated-grid__cutout)
      flex: none
      height: var(--tile-media)
      // A wide product overhangs a narrow tile a little, never its neighbours.
      max-width: min(112%, 140px)
      max-height: none
      object-position: bottom
      filter: drop-shadow(0 8px 6px rgba(var(--v-theme-shadow-primary-600), 0.25))
      transition: transform var(--duration-medium) var(--ease-standard)

    // Room for two lines, a single one sits at the bottom; a longer name grows its row.
    :deep(.category-illustrated-grid__label)
      display: flex
      align-items: flex-end
      justify-content: center
      flex: 1
      min-height: 2.3em
      font-size: clamp(13px, 3.6vw, 14px)
      font-weight: 700
      line-height: 1.15
      letter-spacing: -0.01em
      overflow-wrap: anywhere

// Without any category (front-api down), the gradient ends under the search.
@media (max-width: 959.98px)
  .vitrine-banner:not(:has(.vitrine-banner__categories))
    --banner-slant: 0px
    padding-bottom: 130px

@media (min-width: 600px)
  .vitrine-banner__search
    :deep(.v-field__prepend-inner)
      display: flex

    :deep(.v-field__append-inner)
      gap: var(--space-4)

    :deep(.v-field__input)
      padding-inline: var(--space-12)

    :deep(.v-field__input::placeholder)
      font-size: inherit
      letter-spacing: inherit

    :deep(.v-field-label)
      margin-inline-start: var(--space-12)

  // One row while a tile keeps 112 px (the clamp is then at its minimum), otherwise two balanced rows: the 9999
  // factor turns "the row is too short" into the widest track, that of half the tiles.
  .vitrine-banner__categories :deep(.category-illustrated-grid__list)
    --row: calc(112px * var(--category-count) + 12px * (var(--category-count) - 1))
    --half-track: calc((100% - 12px * (var(--category-half) - 1)) / var(--category-half) - 0.5px)
    grid-template-columns: repeat(auto-fit, minmax(clamp(112px, (var(--row) - 100%) * 9999, var(--half-track)), 1fr))
    column-gap: 12px

// Three columns are narrower than "Réfrigérateurs" there (GOU-4982).
@media (max-width: 359.98px)
  .vitrine-banner__categories :deep(.category-illustrated-grid__list)
    grid-template-columns: repeat(2, minmax(0, 1fr))

@media (min-width: 960px)
  .vitrine-banner
    --banner-slant: 70px
    --tile-media: 98px
    --tile-overhang: 26px
    // 640 px at 1440 x 900; smaller on a narrower or lower screen, the text keeps its place beside it.
    --cluster-width: min(44.5vw, 640px, 71vh)
    // Overhangs the column where the screen has room for it.
    --cluster-shift: clamp(0px, (100vw - 1280px) / 2, 40px)
    display: flex
    // From under the app bar (64 px, of which `--app-bar-radius` runs above) to the bottom of the screen.
    min-height: calc(min(900px, 100vh) - 64px + var(--app-bar-radius))

    &__inner
      flex: 1
      min-width: 0

    &__text
      max-width: min(660px, 100% - var(--cluster-width) + var(--cluster-shift))
      margin-bottom: 78px
      padding-top: clamp(40px, 14vh, 130px)

    &__title
      font-size: clamp(40px, 4.7vw, 67px)

    &__subtitle
      margin: 18px 0 var(--space-24)
      font-size: 20px

    &__search :deep(.v-field)
      --v-field-padding-start: var(--space-16)
      --v-field-padding-end: var(--space-8)
      --v-input-control-height: 60px

    // Three products in % of the cluster, which alone follows the screen.
    &__cluster
      display: block
      position: absolute
      top: 12px
      right: calc(-1 * var(--cluster-shift))
      width: var(--cluster-width)
      aspect-ratio: 640 / 560

      img
        position: absolute
        height: auto
        filter: drop-shadow(0 26px 22px rgba(var(--v-theme-shadow-primary-600), 0.32))

    &__television
      top: 2.5%
      left: -1.3%
      width: 64%

    &__washing-machine
      top: 8.2%
      right: 0
      width: 58.1%

    &__smartphone
      top: 49.3%
      left: 15%
      width: 27.8%

    &__categories
      margin-top: auto
      padding-bottom: var(--space-8)

      :deep(.category-illustrated-grid__list)
        gap: calc(var(--tile-overhang) + 12px) 12px

      :deep(.category-illustrated-grid__card)
        gap: 2px
        padding: 0 6px 14px

      :deep(.category-illustrated-grid__media)
        width: calc(100% + 12px)

      :deep(.category-illustrated-grid__label)
        font-size: 15px
        letter-spacing: normal

// Low screens: the tiles stay in the first one.
@media (min-width: 960px) and (max-height: 820px)
  .vitrine-banner
    &__text
      margin-bottom: 64px
      padding-top: min(8vh, 44px)

    // Wider than 32ch to save a line, but clear of the television, which overhangs its cluster on the left.
    &__subtitle
      max-width: calc(100% - var(--space-24))
      margin: 12px 0 18px
</style>
