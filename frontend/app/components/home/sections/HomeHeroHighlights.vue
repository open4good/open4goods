<script setup lang="ts">
import { computed, ref } from 'vue'

import RoundedCornerCard from '~/components/shared/cards/RoundedCornerCard.vue'
import SectionReveal from '~/components/shared/ui/SectionReveal.vue'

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

const props = withDefaults(
  defineProps<{
    partnersCount?: number
    openDataMillions?: number
    productsCount?: number
    categoriesCount?: number
    impactScoreProductsCount?: number
    impactScoreCategoriesCount?: number
    productsWithoutVerticalCount?: number
    heroBackgroundI18nKey?: string
    highlightsI18nKey?: string
    highlightsFallbackKeys?: string[]
    enableLinks?: boolean
    scrollTargetId?: string
    variant?: 'hero' | 'section'
    // Titles without emoji and texts that go with them (home page v2, GOU-4978, GOU-4982).
    v2?: boolean
  }>(),
  {
    partnersCount: undefined,
    openDataMillions: undefined,
    productsCount: undefined,
    categoriesCount: undefined,
    impactScoreProductsCount: undefined,
    impactScoreCategoriesCount: undefined,
    productsWithoutVerticalCount: undefined,
    heroBackgroundI18nKey: undefined,
    highlightsI18nKey: 'hero.highlights',
    highlightsFallbackKeys: undefined,
    enableLinks: true,
    scrollTargetId: '',
    variant: 'section',
    v2: false,
  }
)

const { t, locale } = useI18n()
const localePath = useLocalePath()

const shouldRenderLinks = computed(() => props.enableLinks)
const scrollTargetId = computed(() => props.scrollTargetId?.trim() ?? '')
const isScrollEnabled = computed(() => Boolean(scrollTargetId.value))
const isHeroVariant = computed(() => props.variant === 'hero')

const resolveTitle = (highlight: 'impact' | 'price' | 'ethics') =>
  props.v2
    ? t(`home.promises.titles.${highlight}`)
    : t(`home.hero.highlights.${highlight}.title`)

const heroHighlightItems = computed<HeroHighlightItem[]>(() => {
  if (isHeroVariant.value) {
    return [
      {
        title: resolveTitle('impact'),
        segments: [{ text: t('home.hero.highlights.impact.subtitle') }],
      },
      {
        title: resolveTitle('price'),
        segments: [{ text: t('home.hero.highlights.price.subtitle') }],
      },
      {
        title: resolveTitle('ethics'),
        segments: [
          {
            text: t('home.hero.highlights.ethics.subtitle'),
            icon: 'breton-flag',
            iconPosition: 'after',
          },
        ],
      },
    ]
  }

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
          text: props.v2
            ? t('home.promises.ethics.millions')
            : `${t('home.hero.ethicsHighlight.millions')} `,
        },
        {
          text: props.v2
            ? t('home.promises.ethics.openData')
            : t('home.hero.ethicsHighlight.openData'),
          to: '/opendata',
        },
      ]
    : []

  const priceSegments: HeroHighlightSegment[] = props.v2
    ? [
        { text: partnersCount, to: localePath({ name: 'partners' }) },
        { text: t('home.promises.price.merchants') },
        { text: productsCount, to: localePath({ name: 'categories' }) },
        { text: t('home.promises.price.products') },
      ]
    : [
        { text: `${t('home.hero.priceHighlight.lead')} ` },
        { text: partnersCount, to: localePath({ name: 'partners' }) },
        { text: ` ${t('home.hero.priceHighlight.merchants')} ` },
        { text: productsCount, to: localePath({ name: 'categories' }) },
        { text: ` ${t('home.hero.priceHighlight.products')}` },
      ]

  const ethicsSegments: HeroHighlightSegment[] = props.v2
    ? [
        ...openDataSegments,
        { text: t('home.promises.ethics.code') },
        { text: t('home.promises.ethics.openSource'), to: '/opensource' },
        {
          text: t('home.promises.ethics.origin'),
          icon: 'breton-flag',
          iconPosition: 'after',
        },
        { text: t('home.promises.ethics.privacy') },
      ]
    : [
        { text: t('home.hero.ethicsHighlight.lead') },
        {
          text: t('home.hero.ethicsHighlight.origin'),
          icon: 'breton-flag',
          iconPosition: 'after',
        },
        ...openDataSegments,
        { text: ` ${t('home.hero.ethicsHighlight.also')} ` },
        { text: t('home.hero.ethicsHighlight.openSource'), to: '/opensource' },
        { text: ` ${t('home.hero.ethicsHighlight.privacy')}` },
      ]

  return [
    {
      title: resolveTitle('impact'),
      icon: 'mdi-leaf',
      segments: [
        {
          text: `${t(
            props.v2
              ? 'home.promises.impact.lead'
              : 'home.hero.impactHighlight.lead'
          )} `,
        },
        { text: t('home.hero.impactHighlight.link'), to: '/impact-score' },
        { text: ` ${t('home.hero.impactHighlight.forProducts')} ` },
        { text: impactProducts, to: localePath({ name: 'search' }) },
        { text: ` ${t('home.hero.impactHighlight.inCategories')} ` },
        { text: impactCategories, to: localePath({ name: 'categories' }) },
        { text: ` ${t('home.hero.impactHighlight.categories')}` },
      ],
    },
    {
      title: resolveTitle('price'),
      icon: 'mdi-currency-eur',
      segments: priceSegments,
    },
    {
      title: resolveTitle('ethics'),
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

const scrollCtaLabel = (title: string) =>
  t('home.hero.highlightsScrollCta', { title })

const handleHighlightClick = () => {
  if (!isScrollEnabled.value || !import.meta.client) {
    return
  }

  const target = document.getElementById(scrollTargetId.value)
  target?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

const resolveHighlightStyle = (index: number) => {
  if (!isHeroVariant.value) {
    return undefined
  }

  const tilt = index % 2 === 0 ? '-1.6deg' : '1.3deg'
  const offset = '0px'

  return {
    '--tilt-default-angle': tilt,
    '--tilt-default-offset': offset,
  } as Record<string, string>
}

const unlockedHighlightIndexes = ref(new Set<number>())

const unlockHighlight = (index: number) => {
  if (unlockedHighlightIndexes.value.has(index)) {
    return
  }

  const next = new Set(unlockedHighlightIndexes.value)
  next.add(index)
  unlockedHighlightIndexes.value = next
}

const isHighlightUnlocked = (index: number) =>
  unlockedHighlightIndexes.value.has(index)
</script>

<template>
  <div
    class="home-hero-highlights"
    :class="{
      'home-hero-highlights--hero': isHeroVariant,
      'home-hero-highlights--section': !isHeroVariant,
    }"
    role="list"
  >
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
            :class="{
              'home-tilt-lock': isHeroVariant,
              'home-tilt-lock--unlocked':
                isHeroVariant && isHighlightUnlocked(index),
            }"
            surface="strong"
            accent-corner="bottom-right"
            corner-variant="none"
            corner-size="lg"
            rounded="lg"
            :selectable="isScrollEnabled"
            :elevation="0"
            :hover-elevation="0"
            :aria-label="
              isScrollEnabled ? scrollCtaLabel(item.title) : undefined
            "
            :style="resolveHighlightStyle(index)"
            @click="handleHighlightClick"
            @pointerenter="unlockHighlight(index)"
            @focusin="unlockHighlight(index)"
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
                    v-if="segment.to && shouldRenderLinks"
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
                        shouldRenderLinks &&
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
                        shouldRenderLinks &&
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

@media (min-width: 960px)
  .home-hero-highlights--hero
    .home-hero-highlights__col:nth-child(odd) .home-hero-highlights__card
      /* --tilt-default-offset: -12px */

    .home-hero-highlights__col:nth-child(even) .home-hero-highlights__card
      /* --tilt-default-offset: 12px */
</style>
