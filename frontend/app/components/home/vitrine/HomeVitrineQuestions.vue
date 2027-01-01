<script setup lang="ts">
// Last section of the "Vitrine" home page (GOU-5948): questions and search on a slanted gradient, and a wine cooler
// that overhangs the footer from 960 px on. The answers are in the server HTML, folded in `<details>`.
import { computed } from 'vue'
import HomeContactCard from '~/components/home/HomeContactCard.vue'
import SearchSuggestField from '~/components/search/SearchSuggestField.vue'
import SectionReveal from '~/components/shared/ui/SectionReveal.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import { homeVitrineObject } from '~/utils/home-vitrine-visuals'

interface FaqItem {
  question: string
  answer: string
  blocId: string
  isImpactScore?: boolean
  isContact?: boolean
  ctaLabel?: string
  ctaAria?: string
}

defineProps<{
  items: readonly FaqItem[]
  categoriesLandingUrl: string
  minSuggestionQueryLength: number
}>()

const searchQuery = defineModel<string>('searchQuery', { required: true })

const emit = defineEmits<{
  submit: []
  'select-category': [payload: CategorySuggestionItem]
  'select-product': [payload: ProductSuggestionItem]
}>()

const { t, tm } = useI18n()
const localePath = useLocalePath()

const wineCooler = homeVitrineObject('wine-cooler')

// A plain `string` key keeps `tm` from instantiating the whole message schema.
const placeholdersKey: string = 'home.hero.search.placeholders'
const placeholders = computed(() => {
  const values: unknown = tm(placeholdersKey)
  return Array.isArray(values) ? values.map(String) : []
})
</script>

<template>
  <div class="vitrine-questions" data-testid="home-questions">
    <div class="vitrine-questions__panel">
      <div class="vitrine-questions__inner">
        <section aria-labelledby="home-faq-title">
          <SectionReveal transition="fade">
            <h2 id="home-faq-title" class="vitrine-questions__title">
              {{ t('home.faq.vitrineTitle') }}
            </h2>
            <div class="vitrine-questions__list">
              <details v-for="item in items" :key="item.blocId">
                <summary
                  class="d-flex align-center justify-space-between ga-4 py-2"
                >
                  <h3>{{ item.question }}</h3>
                  <v-icon icon="mdi-chevron-down" size="24" />
                </summary>
                <div class="vitrine-questions__answer">
                  <HomeContactCard v-if="item.isContact" />
                  <p v-else>
                    {{ item.answer }}
                    <NuxtLink
                      v-if="item.isImpactScore && item.ctaLabel"
                      :to="localePath('/impact-score')"
                      :aria-label="item.ctaAria || item.ctaLabel"
                      >{{ item.ctaLabel }}</NuxtLink
                    >
                  </p>
                </div>
              </details>
            </div>
          </SectionReveal>
        </section>

        <section
          class="vitrine-questions__search"
          aria-labelledby="home-cta-title"
        >
          <SectionReveal transition="slide-y">
            <h2 id="home-cta-title" class="vitrine-questions__title">
              {{ t('home.cta.title') }}
            </h2>
            <form
              class="vitrine-questions__form"
              role="search"
              @submit.prevent="emit('submit')"
            >
              <SearchSuggestField
                v-model="searchQuery"
                :label="t('home.hero.search.label')"
                :placeholder="placeholders"
                :aria-label="t('home.hero.search.label')"
                :min-chars="minSuggestionQueryLength"
                :scan-desktop="false"
                :voice-desktop="true"
                @submit="emit('submit')"
                @select-category="emit('select-category', $event)"
                @select-product="emit('select-product', $event)"
              >
                <!-- VField cancels a click whose target is not the focused element (GOU-4146): .stop keeps it away. -->
                <template #append-inner>
                  <v-btn
                    class="vitrine-questions__submit"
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
            <v-btn
              class="vitrine-questions__categories"
              :to="categoriesLandingUrl"
              variant="flat"
              height="52"
            >
              {{ t('home.cta.browseTaxonomy') }}
            </v-btn>
          </SectionReveal>
        </section>
      </div>
    </div>

    <!-- Outside the panel, whose shape would cut it. -->
    <img
      class="vitrine-questions__cooler"
      v-bind="wineCooler"
      sizes="(min-width: 960px) min(18vw, 230px), 92px"
      alt=""
      loading="lazy"
      decoding="async"
      data-parallax="-0.03"
      data-parallax-drift
    />
  </div>
</template>

<style scoped lang="sass">
// Exception of the home page to the charter (docs/design/echelles.md): slanted gradient, title sizes, shadows at rest.
// The gradient is the background of the texts' own box, so that their contrast is measured against it. Its slant is in
// pixels: an open question does not change it.
.vitrine-questions
  --slant: 35px
  position: relative
  // Above the footer, whose columns are at 1.
  z-index: 2
  color: rgb(var(--v-theme-text-on-gradient))

  &__panel
    // The cooler stands beside the button, and under it below 375 px: its height and its movement set the last value.
    padding: 100px var(--home-vitrine-gutter, 20px) clamp(118px, 566px - 110vw, 170px)
    background: linear-gradient(115deg, rgb(var(--v-theme-gradient-start)), rgb(var(--v-theme-gradient-end)))
    clip-path: polygon(0 0, 100% var(--slant), 100% 100%, 0 100%)

  &__inner
    display: grid
    grid-template-columns: minmax(0, 1fr)
    gap: 48px
    max-width: var(--home-vitrine-width, 1240px)
    margin-inline: auto

  &__title
    margin: 0
    font-size: clamp(32px, 4.4vw, 60px)
    font-weight: 700
    line-height: 1.05
    letter-spacing: -0.02em
    text-wrap: balance

  &__list
    margin-top: 28px

    details
      border-top: 2px solid currentColor

      &:last-of-type
        border-bottom: 2px solid currentColor

      // Vuetify makes every box inherit it, and the slots inside `<details>` do not pass it on.
      > *
        box-sizing: border-box

    summary
      min-height: 64px
      list-style: none
      cursor: pointer

      &::-webkit-details-marker
        display: none

    h3
      margin: 0
      font-size: 19px
      font-weight: 700
      line-height: 1.25
      letter-spacing: normal
      text-wrap: balance

    details[open] summary .v-icon
      rotate: 180deg

  &__answer
    padding-bottom: 20px

    // Its own fill lets the gradient show through.
    :deep(.home-contact-redirect__card)
      background: rgb(var(--v-theme-surface-card))

    p
      max-width: 62ch
      margin: 0
      padding-inline-end: 40px
      font-size: 17px
      line-height: 1.5

    p a
      color: inherit
      text-decoration: underline

  // The ring of a focus on the gradient (docs/design/couleurs.md § 4.2).
  summary:focus-visible,
  a:focus-visible
    outline: 2px solid rgb(var(--v-theme-text-on-gradient))
    outline-offset: 2px

  &__form
    max-width: 600px
    margin: 28px 0 20px
    border-radius: var(--radius-card, 16px)
    box-shadow: var(--shadow-3)

    :deep(.v-field)
      --v-field-padding-start: var(--space-12)
      --v-field-padding-end: var(--space-4)
      --v-input-control-height: 54px
      align-items: center
      background: rgb(var(--v-theme-surface-card))
      box-shadow: none

    // As in the banner: full opacity in text.secondary, Vuetify fades both under AA.
    :deep(.v-field-label),
    :deep(.v-field--active input::placeholder)
      color: rgb(var(--v-theme-text-secondary))
      opacity: 1

  &__submit
    border-radius: var(--radius-control, 8px)
    background: rgb(var(--v-theme-gradient-start))
    color: rgb(var(--v-theme-text-on-gradient))

  &__categories
    padding-inline: 24px
    border-radius: var(--radius-control, 8px)
    background: rgb(var(--v-theme-text-on-gradient))
    color: rgb(var(--v-theme-surface-card))
    font-size: 17px
    font-weight: 700
    letter-spacing: normal
    text-transform: none

    // No light surface in dark.
    .v-theme--dark-v1 &
      background: rgb(var(--v-theme-surface-card))
      color: inherit

  // Decorative: never over a link nor a text, and a click goes through it.
  &__cooler
    position: absolute
    right: 12px
    bottom: 30px
    width: min(92px, 23.5vw)
    height: auto
    filter: drop-shadow(0 20px 16px rgba(var(--v-theme-shadow-primary-600), 0.4))
    pointer-events: none

// The buttons of the field leave little room on a phone: as in the banner, no decorative magnifier.
@media (max-width: 599.98px)
  .vitrine-questions__form
    :deep(.v-field__append-inner)
      gap: 0

    :deep(.v-field__prepend-inner)
      display: none

    :deep(.v-field__input)
      padding-inline: 2px 0

    :deep(.v-field__input::placeholder)
      font-size: 12px
      letter-spacing: 0

    :deep(.v-field-label)
      margin-inline-start: 2px
      font-size: clamp(14px, 4vw, 16px)

@media (min-width: 960px)
  .vitrine-questions
    --slant: 106px

    &__panel
      padding-block: 170px 120px

    &__inner
      grid-template-columns: repeat(2, minmax(0, 1fr))
      gap: 80px

    // Room for the cooler under the field.
    &__search
      padding-bottom: 120px

    &__form :deep(.v-field)
      --v-field-padding-start: var(--space-16)
      --v-field-padding-end: var(--space-8)
      --v-input-control-height: 60px

    // 36 px over the footer, and 65 at most with its movement: the texts of the footer start there.
    &__cooler
      right: max(12px, (100% - var(--home-vitrine-width, 1240px)) / 2 - 60px)
      bottom: -36px
      width: min(18vw, 230px)
</style>
