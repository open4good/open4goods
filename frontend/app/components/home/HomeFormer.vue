<script setup lang="ts">
// Former home page, shown when `homeVitrineEnabled` is off: the way back from the "Vitrine" one (GOU-5949). Same data and
// events as `HomeVitrine`, which the page shows by default.
import { computed, type DeepReadonly } from 'vue'
import HomeAssistantSection from '~/components/home/sections/HomeAssistantSection.vue'
import HomeBannerSection from '~/components/home/sections/HomeBannerSection.vue'
import HomeBlogSection from '~/components/home/sections/HomeBlogSection.vue'
import HomeCrawlLinksSection from '~/components/home/sections/HomeCrawlLinksSection.vue'
import HomeCtaSection from '~/components/home/sections/HomeCtaSection.vue'
import HomeFaqSection from '~/components/home/sections/HomeFaqSection.vue'
import HomeSolutionSection from '~/components/home/sections/HomeSolutionSection.vue'
import ParallaxWidget from '~/components/shared/ui/ParallaxWidget.vue'
import SectionReveal from '~/components/shared/ui/SectionReveal.vue'
import { useParallaxConfig } from '~/composables/useParallaxConfig'
import { useThemedAsset } from '~/composables/useThemedAsset'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import type { VerticalConfigDto } from '~~/shared/api-client'
import {
  PARALLAX_SECTION_KEYS,
  type ParallaxLayerConfig,
  type ParallaxSectionKey,
} from '~~/config/theme/assets'

const props = defineProps<{
  minSuggestionQueryLength: number
  verticals: readonly DeepReadonly<VerticalConfigDto>[]
  partnersCount: number
  openDataMillions?: number
  productsCount?: number
  impactScoreProductsCount?: number
  impactScoreCategoriesCount?: number
  hasBlog: boolean
  blogLoading: boolean
  blogItems: InstanceType<typeof HomeBlogSection>['$props']['items']
  faqItems: InstanceType<typeof HomeFaqSection>['$props']['items']
  categoriesLandingUrl: string
}>()

const searchQuery = defineModel<string>('searchQuery', { required: true })

const emit = defineEmits<{
  submit: []
  'select-category': [payload: CategorySuggestionItem]
  'select-product': [payload: ProductSuggestionItem]
}>()

const { t } = useI18n()

const parallaxConfig = useParallaxConfig()
const resolveParallaxAssets = () =>
  PARALLAX_SECTION_KEYS.reduce<
    Record<ParallaxSectionKey, ParallaxLayerConfig[]>
  >(
    (acc, section) => ({
      ...acc,
      [section]: [],
    }),
    {} as Record<ParallaxSectionKey, ParallaxLayerConfig[]>
  )

const parallaxLayersLight = resolveParallaxAssets()
const parallaxLayersDark = resolveParallaxAssets()

type ParallaxSectionRenderConfig = {
  backgroundLight: ParallaxLayerConfig[]
  backgroundDark: ParallaxLayerConfig[]
  overlayOpacity: number
  parallaxAmount: number
  maxOffsetRatio: number | null
}

const parallaxBackgrounds = computed<
  Record<ParallaxSectionKey, ParallaxSectionRenderConfig>
>(() =>
  PARALLAX_SECTION_KEYS.reduce<
    Record<ParallaxSectionKey, ParallaxSectionRenderConfig>
  >(
    (acc, section) => ({
      ...acc,
      [section]: {
        backgroundLight: parallaxLayersLight[section] || [],
        backgroundDark: parallaxLayersDark[section] || [],
        overlayOpacity: parallaxConfig.value?.[section]?.overlay ?? 0,
        parallaxAmount: parallaxConfig.value?.[section]?.parallaxAmount ?? 0,
        maxOffsetRatio: parallaxConfig.value?.[section]?.maxOffsetRatio ?? null,
      },
    }),
    {} as Record<ParallaxSectionKey, ParallaxSectionRenderConfig>
  )
)

const aplatSuffixes = ['left', 'center', 'right']

const getRandomSuffix = (): string =>
  aplatSuffixes[Math.floor(Math.random() * aplatSuffixes.length)] ?? 'center'

const essentialsAplatSuffix = useState('home-aplat-essentials', getRandomSuffix)
const blogAplatSuffix = useState('home-aplat-blog', getRandomSuffix)

const resolveAplatCandidates = (suffix: string) => [
  `parallax/parallax-aplats-${suffix}.svg`,
  'parallax/parallax-aplats.svg',
]

const parallaxAplatEssentials = useThemedAsset(
  computed(() => resolveAplatCandidates(essentialsAplatSuffix.value))
)
const parallaxAplatBlog = useThemedAsset(
  computed(() =>
    props.hasBlog ? resolveAplatCandidates(blogAplatSuffix.value) : undefined
  )
)

const solutionBenefits = computed(() => [
  {
    icon: 'mdi-clock-outline',
    label: String(t('home.solution.benefits.time.title')),
    description: String(t('home.solution.v2.timeDescription')),
  },
  {
    icon: 'mdi-piggy-bank-outline',
    label: String(t('home.solution.benefits.savings.title')),
    description: String(t('home.solution.benefits.savings.description')),
  },
  {
    icon: 'mdi-leaf',
    label: String(t('home.solution.benefits.planet.title')),
    description: String(t('home.solution.v2.planetDescription')),
  },
  {
    icon: 'mdi-shield-check-outline',
    label: String(t('home.solution.v2.trustTitle')),
    description: String(t('home.solution.v2.trustDescription')),
  },
])
</script>

<template>
  <div>
    <HomeBannerSection
      v-model:search-query="searchQuery"
      :verticals="verticals"
      :min-suggestion-query-length="minSuggestionQueryLength"
      @submit="emit('submit')"
      @select-category="emit('select-category', $event)"
      @select-product="emit('select-product', $event)"
    />
    <div class="home-page">
      <div class="home-page__sections">
        <ParallaxWidget
          class="home-page__parallax"
          reverse
          :gapless="true"
          :background-light="parallaxBackgrounds?.essentials?.backgroundLight"
          :background-dark="parallaxBackgrounds?.essentials?.backgroundDark"
          :overlay-opacity="parallaxBackgrounds?.essentials?.overlayOpacity"
          :parallax-amount="parallaxBackgrounds?.essentials?.parallaxAmount"
          :max-offset-ratio="parallaxBackgrounds?.essentials?.maxOffsetRatio"
          :enable-aplats="true"
          :aplat-svg="parallaxAplatEssentials"
        >
          <section
            id="home-essentials"
            class="home-page__section-wrapper home-page__stack"
          >
            <!-- This section starts in the first screen at 1440 px, it shows from the server render. -->
            <SectionReveal class="home-page__section" transition="none">
              <template #default="{ reveal }">
                <HomeSolutionSection
                  :benefits="solutionBenefits"
                  :reveal="reveal"
                />
              </template>
            </SectionReveal>
          </section>
        </ParallaxWidget>

        <HomeAssistantSection :verticals="verticals" />

        <section
          id="home-promises"
          class="home-page__section-wrapper home-page__stack home-page__promises"
          :aria-label="t('home.promises.ariaLabel')"
        >
          <SectionReveal class="home-page__section" transition="slide-y">
            <template #default="{ reveal }">
              <div
                class="home-page__promises-content"
                :class="{ 'home-page__promises-content--visible': reveal }"
              >
                <HomeHeroHighlights
                  :partners-count="partnersCount"
                  :open-data-millions="openDataMillions"
                  :products-count="productsCount"
                  :impact-score-products-count="impactScoreProductsCount"
                  :impact-score-categories-count="impactScoreCategoriesCount"
                />
              </div>
            </template>
          </SectionReveal>
        </section>

        <ParallaxWidget
          v-if="hasBlog"
          class="home-page__parallax"
          reverse
          :background-light="parallaxBackgrounds.blog.backgroundLight"
          :background-dark="parallaxBackgrounds.blog.backgroundDark"
          :overlay-opacity="parallaxBackgrounds.blog.overlayOpacity"
          :parallax-amount="parallaxBackgrounds.blog.parallaxAmount"
          :max-offset-ratio="parallaxBackgrounds.blog.maxOffsetRatio"
          :enable-aplats="true"
          :aplat-svg="parallaxAplatBlog"
        >
          <section
            id="home-knowledge-blog"
            class="home-page__section-wrapper home-page__stack"
          >
            <SectionReveal class="home-page__section" transition="slide-x">
              <template #default="{ reveal }">
                <HomeBlogSection
                  :loading="blogLoading"
                  :items="blogItems"
                  :reveal="reveal"
                />
              </template>
            </SectionReveal>
          </section>
        </ParallaxWidget>

        <HomeCrawlLinksSection />

        <ParallaxWidget
          class="home-page__parallax home-page__parallax--centered"
          reverse
          :background-light="parallaxBackgrounds.cta.backgroundLight"
          :background-dark="parallaxBackgrounds.cta.backgroundDark"
          :overlay-opacity="parallaxBackgrounds.cta.overlayOpacity"
          :parallax-amount="parallaxBackgrounds.cta.parallaxAmount"
          :max-offset-ratio="parallaxBackgrounds.cta.maxOffsetRatio"
          content-align="center"
        >
          <v-container fluid class="max_large mx-auto px-4">
            <v-row>
              <v-col cols="12" md="6">
                <SectionReveal class="home-page__section" transition="fade">
                  <template #default="{ reveal }">
                    <HomeFaqSection :items="faqItems" :reveal="reveal" />
                  </template>
                </SectionReveal>
              </v-col>

              <v-col cols="12" md="6">
                <SectionReveal class="home-page__section" transition="slide-y">
                  <template #default="{ reveal }">
                    <HomeCtaSection
                      v-model:search-query="searchQuery"
                      :categories-landing-url="categoriesLandingUrl"
                      :min-suggestion-query-length="minSuggestionQueryLength"
                      :reveal="reveal"
                      @submit="emit('submit')"
                      @select-category="emit('select-category', $event)"
                      @select-product="emit('select-product', $event)"
                    />
                  </template>
                </SectionReveal>
              </v-col>
            </v-row>
          </v-container>
        </ParallaxWidget>
      </div>
    </div>
  </div>
</template>

<style scoped lang="sass">
.home-page
  display: flex
  flex-direction: column
  gap: 0
  background-color: transparent

.home-page__sections
  display: flex
  flex-direction: column
  gap: 0
  background: transparent

.home-page__parallax
  border-radius: 0
  box-shadow: none
  overflow: hidden

.home-page__parallax--centered :deep(.home-section:not(.home-faq))
  text-align: center

.home-page__stack
  display: flex
  flex-direction: column
  gap: clamp(1.5rem, 4vw, 2.25rem)

.home-page__section
  width: 100%

.home-page__promises
  padding: clamp(3rem, 8vw, 6rem) clamp(1.5rem, 6vw, 4rem)
  background: linear-gradient(
    160deg,
    rgba(var(--v-theme-surface-ice-050), 0.9) 0%,
    rgba(var(--v-theme-surface-page), 0.98) 60%,
    rgba(var(--v-theme-surface-page), 0.9) 100%
  )
  position: relative
  &::before
    content: ''
    position: absolute
    inset: 0
    background: radial-gradient(circle at 10% 10%, rgba(var(--v-theme-hero-gradient-start), 0.05), transparent 30%), radial-gradient(circle at 90% 90%, rgba(var(--v-theme-hero-gradient-end), 0.05), transparent 30%)
    pointer-events: none


.home-page__promises-content
  max-width: 1100px
  margin: 0 auto
  opacity: 0
  transform: translateY(20px)
  transition: opacity var(--duration-long) var(--ease-standard), transform var(--duration-long) var(--ease-standard)

.home-page__promises-content--visible
  opacity: 1
  transform: translateY(0)

@media (prefers-reduced-motion: reduce)
  .home-page__promises-content
    opacity: 1
    transform: none
    transition: none
</style>
