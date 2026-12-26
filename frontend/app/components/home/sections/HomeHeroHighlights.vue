<script setup lang="ts">
import { computed } from 'vue'

import RoundedCornerCard from '~/components/shared/cards/RoundedCornerCard.vue'
import SectionReveal from '~/components/shared/ui/SectionReveal.vue'
import { DEFAULT_EDITION } from '~~/shared/utils/editions'
import { normalizeLocale } from '~~/shared/utils/localized-routes'

type HeroHighlightSegment = {
  text: string
  to?: string
  icon?: string
  iconPosition?: 'before' | 'after'
}

type HeroHighlightItem = {
  title: string
  icon?: string
  segments: HeroHighlightSegment[]
}

const props = defineProps<{
  partnersCount?: number
  openDataMillions?: number
  productsCount?: number
  impactScoreProductsCount?: number
  impactScoreCategoriesCount?: number
}>()

const { t, locale } = useI18n()
const localePath = useLocalePath()
// The counts of front-api are those of the French market, whatever the edition (GOU-5346).
const isFrenchMarket = computed(
  () => normalizeLocale(locale.value) === DEFAULT_EDITION
)

const heroHighlightItems = computed<HeroHighlightItem[]>(() => {
  const impactProducts = formatCount(props.impactScoreProductsCount ?? 0) ?? '0'
  const impactCategories =
    formatCount(props.impactScoreCategoriesCount ?? 0) ?? '0'
  const partnersCount = formatCount(props.partnersCount ?? 0) ?? '0'
  const productsCount = formatCount(props.productsCount ?? 0) ?? '0'
  // Without a count, the whole open data sentence is left out (GOU-5208).
  const openDataMillions = props.openDataMillions
    ? formatCount(props.openDataMillions)
    : null
  const openDataSegments: HeroHighlightSegment[] = openDataMillions
    ? [
        { text: openDataMillions, to: '/opendata' },
        {
          text: t('home.promises.ethics.millions'),
        },
        {
          text: t('home.promises.ethics.openData'),
          to: '/opendata',
        },
      ]
    : []

  const impactCountSegments: HeroHighlightSegment[] = isFrenchMarket.value
    ? [
        { text: ` ${t('home.hero.impactHighlight.forProducts')} ` },
        { text: impactProducts, to: localePath({ name: 'search' }) },
        { text: ` ${t('home.hero.impactHighlight.inCategories')} ` },
      ]
    : [{ text: t('home.hero.impactHighlight.withoutCount') }]

  const priceSegments: HeroHighlightSegment[] = isFrenchMarket.value
    ? [
        { text: partnersCount, to: localePath({ name: 'partners' }) },
        { text: t('home.promises.price.merchants') },
        { text: productsCount, to: localePath({ name: 'categories' }) },
        { text: t('home.promises.price.products') },
      ]
    : [
        { text: t('home.promises.price.withoutCounts.lead') },
        {
          text: t('home.promises.price.withoutCounts.partners'),
          to: localePath({ name: 'partners' }),
        },
        { text: t('home.promises.price.withoutCounts.timing') },
      ]

  const ethicsSegments: HeroHighlightSegment[] = [
    ...openDataSegments,
    { text: t('home.promises.ethics.code') },
    { text: t('home.promises.ethics.openSource'), to: '/opensource' },
    {
      text: t('home.promises.ethics.origin'),
      icon: isFrenchMarket.value ? 'breton-flag' : undefined,
      iconPosition: 'after',
    },
    { text: t('home.promises.ethics.privacy') },
  ]

  return [
    {
      title: t('home.promises.titles.impact'),
      icon: 'mdi-leaf',
      segments: [
        {
          text: `${t('home.promises.impact.lead')} `,
        },
        { text: t('home.hero.impactHighlight.link'), to: '/impact-score' },
        ...impactCountSegments,
        { text: impactCategories, to: localePath({ name: 'categories' }) },
        { text: ` ${t('home.hero.impactHighlight.categories')}` },
      ],
    },
    {
      title: t('home.promises.titles.price'),
      icon: 'mdi-currency-eur',
      segments: priceSegments,
    },
    {
      title: t('home.promises.titles.ethics'),
      icon: 'mdi-shield-check',
      segments: ethicsSegments,
    },
  ]
})

const formatCount = (value?: number) => {
  if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) {
    return null
  }

  try {
    return new Intl.NumberFormat(locale.value).format(value)
  } catch {
    return String(value)
  }
}

const resolveSegmentIcon = (icon?: string) => {
  if (!icon) {
    return null
  }

  switch (icon) {
    case 'breton-flag':
      return '/images/icons/breton-flag.svg'
    default:
      return null
  }
}
</script>

<template>
  <div class="home-hero-highlights home-hero-highlights--section" role="list">
    <v-row align="stretch" class="mb-8" justify="center">
      <v-col
        v-for="(item, index) in heroHighlightItems"
        :key="`hero-highlight-${index}`"
        cols="12"
        md="4"
        class="home-hero-highlights__col"
      >
        <SectionReveal
          class="home-hero-highlights__reveal"
          transition="fade"
          :style="{ transitionDelay: `${index * 150}ms` }"
        >
          <RoundedCornerCard
            class="home-hero-highlights__card"
            surface="strong"
            accent-corner="bottom-right"
            corner-variant="none"
            corner-size="lg"
            rounded="lg"
            :selectable="false"
            :elevation="0"
            :hover-elevation="0"
          >
            <div
              class="home-hero-highlights__card-content d-flex flex-column align-center text-center ga-2"
              role="listitem"
            >
              <v-icon
                v-if="item.icon"
                size="48"
                color="action-secondary"
                class="home-hero-highlights__icon-main mb-2"
              >
                {{ item.icon }}
              </v-icon>
              <h2 class="home-hero-highlights__title ma-0 font-weight-bold">
                {{ item.title }}
              </h2>
              <p class="home-hero-highlights__description ma-0">
                <template
                  v-for="(segment, segmentIndex) in item.segments"
                  :key="`hero-highlight-${index}-segment-${segmentIndex}`"
                >
                  <NuxtLink
                    v-if="segment.to"
                    class="home-hero-highlights__link"
                    :to="segment.to"
                  >
                    <span
                      v-if="
                        segment.icon &&
                        resolveSegmentIcon(segment.icon) &&
                        segment.iconPosition !== 'after'
                      "
                      class="home-hero-highlights__icon"
                    >
                      <img
                        :src="resolveSegmentIcon(segment.icon) ?? ''"
                        alt=""
                        aria-hidden="true"
                      />
                    </span>
                    {{
                      segmentIndex > 0 && !/^[.,;!?)]/.test(segment.text)
                        ? ` ${segment.text}`
                        : segment.text
                    }}
                    <span
                      v-if="
                        segment.icon &&
                        resolveSegmentIcon(segment.icon) &&
                        segment.iconPosition === 'after'
                      "
                      class="home-hero-highlights__icon"
                    >
                      <img
                        :src="resolveSegmentIcon(segment.icon) ?? ''"
                        alt=""
                        aria-hidden="true"
                      />
                    </span>
                  </NuxtLink>
                  <span v-else>
                    <span
                      v-if="
                        segment.icon &&
                        resolveSegmentIcon(segment.icon) &&
                        segment.iconPosition !== 'after'
                      "
                      class="home-hero-highlights__icon"
                    >
                      <img
                        :src="resolveSegmentIcon(segment.icon) ?? ''"
                        alt=""
                        aria-hidden="true"
                      />
                    </span>
                    {{
                      segmentIndex > 0 && !/^[.,;!?)]/.test(segment.text)
                        ? ` ${segment.text}`
                        : segment.text
                    }}
                    <span
                      v-if="
                        segment.icon &&
                        resolveSegmentIcon(segment.icon) &&
                        segment.iconPosition === 'after'
                      "
                      class="home-hero-highlights__icon"
                    >
                      <img
                        :src="resolveSegmentIcon(segment.icon) ?? ''"
                        alt=""
                        aria-hidden="true"
                      />
                    </span>
                  </span>
                </template>
              </p>
            </div>
          </RoundedCornerCard>
        </SectionReveal>
      </v-col>
    </v-row>
  </div>
</template>

<style scoped lang="sass">


.home-hero-highlights__reveal
  width: 100%
  height: 100%
  display: flex

  /* Target component root (transition) and inner content */
  :deep(> *)
    width: 100%
    height: 100%
    display: flex
    flex-direction: column
    flex: 1

    /* Target the inner div containing the slot */
    > div
      width: 100%
      height: 100%
      display: flex
      flex-direction: column
      flex: 1


.home-hero-highlights__col
  display: flex

.home-hero-highlights__card
  height: 100%
  width: 100%

  :deep(.rounded-card__content)
    min-height: auto

// .home-hero-highlights__card-content styles now handled by utility classes: d-flex flex-column align-center text-center ga-2

.home-hero-highlights__title
  // margin, font-weight now handled by utility classes: ma-0 font-weight-bold
  color: rgb(var(--v-theme-text-primary))
  font-size: 1rem

.home-hero-highlights__description
  // margin now handled by utility class: ma-0
  color: rgb(var(--v-theme-text-secondary))
  line-height: 1.5
  font-size: 0.95rem
  overflow-wrap: anywhere

.home-hero-highlights__icon-main
  transition: transform var(--duration-long) var(--ease-standard)
  filter: drop-shadow(0 2px 4px rgba(var(--v-theme-shadow-primary-600), 0.1))

.home-hero-highlights__card:hover .home-hero-highlights__icon-main
  transform: scale(1.1) translateY(-4px)


.home-hero-highlights__link
  color: rgb(var(--v-theme-text-primary))
  font-weight: 600
  text-decoration: underline
  text-decoration-thickness: 0.08em
  text-underline-offset: 0.1em

.home-hero-highlights__icon
  display: inline-flex
  align-items: center
  margin-inline: var(--space-4)
  vertical-align: text-bottom

  img
    width: 1rem
    height: 1rem
    display: inline-block
    vertical-align: middle

.home-hero-highlights--section
  margin-top: clamp(1rem, 3vw, 1.5rem)
</style>
