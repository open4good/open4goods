<script setup lang="ts">
// "Vitrine" home page (GOU-5943), behind `homeVitrineEnabled`. The page keeps the data, the SEO and the JSON-LD: this
// shell only places the sections. Each one is replaced in its own lot; until then the section of the former page stays.
import { useTemplateRef, type DeepReadonly } from 'vue'
import HomeBlogSection from '~/components/home/sections/HomeBlogSection.vue'
import HomeCtaSection from '~/components/home/sections/HomeCtaSection.vue'
import HomeFaqSection from '~/components/home/sections/HomeFaqSection.vue'
import HomeHeroHighlights from '~/components/home/sections/HomeHeroHighlights.vue'
import HomeSolutionSection from '~/components/home/sections/HomeSolutionSection.vue'
import HomeVitrineAssistant from '~/components/home/vitrine/HomeVitrineAssistant.vue'
import HomeVitrineBanner from '~/components/home/vitrine/HomeVitrineBanner.vue'
import HomeVitrineGuides from '~/components/home/vitrine/HomeVitrineGuides.vue'
import SectionReveal from '~/components/shared/ui/SectionReveal.vue'
import { useHomeParallax } from '~/composables/useHomeParallax'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import type { VerticalConfigDto } from '~~/shared/api-client'

defineProps<{
  minSuggestionQueryLength: number
  verticals: readonly DeepReadonly<VerticalConfigDto>[]
  benefits: InstanceType<typeof HomeSolutionSection>['$props']['benefits']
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

useHomeParallax(useTemplateRef<HTMLElement>('root'))
</script>

<template>
  <div ref="root" class="home-vitrine" data-testid="home-vitrine">
    <HomeVitrineBanner
      v-model:search-query="searchQuery"
      :min-suggestion-query-length="minSuggestionQueryLength"
      :verticals="verticals"
      @submit="emit('submit')"
      @select-category="emit('select-category', $event)"
      @select-product="emit('select-product', $event)"
    />

    <div class="home-page">
      <section id="home-essentials">
        <SectionReveal transition="none">
          <template #default="{ reveal }">
            <HomeSolutionSection :benefits="benefits" :reveal="reveal" />
          </template>
        </SectionReveal>
      </section>

      <section
        id="home-promises"
        class="home-vitrine__promises"
        :aria-label="t('home.promises.ariaLabel')"
      >
        <SectionReveal transition="slide-y">
          <HomeHeroHighlights
            :partners-count="partnersCount"
            :open-data-millions="openDataMillions"
            :products-count="productsCount"
            :impact-score-products-count="impactScoreProductsCount"
            :impact-score-categories-count="impactScoreCategoriesCount"
          />
        </SectionReveal>
      </section>

      <HomeVitrineAssistant :verticals="verticals" />

      <HomeVitrineGuides :verticals="verticals" />

      <section v-if="hasBlog" id="home-knowledge-blog">
        <SectionReveal transition="slide-x">
          <template #default="{ reveal }">
            <HomeBlogSection
              :loading="blogLoading"
              :items="blogItems"
              :reveal="reveal"
            />
          </template>
        </SectionReveal>
      </section>

      <v-container fluid class="max_large mx-auto px-4">
        <v-row>
          <v-col cols="12" md="6">
            <SectionReveal transition="fade">
              <template #default="{ reveal }">
                <HomeFaqSection :items="faqItems" :reveal="reveal" />
              </template>
            </SectionReveal>
          </v-col>

          <v-col cols="12" md="6" class="text-center">
            <SectionReveal transition="slide-y">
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
    </div>
  </div>
</template>

<style scoped lang="sass">
.home-vitrine
  // Content column shared by the sections of this page: 1 240 px, 100 px from the edge at 1 440 px.
  --home-vitrine-width: 1240px
  --home-vitrine-gutter: 20px
  // The slanted shapes and the products that move or overhang never widen the page.
  overflow-x: clip

  &__promises
    padding: clamp(3rem, 8vw, 6rem) clamp(1.5rem, 6vw, 4rem)

    :deep(.section-reveal__content)
      max-width: 1100px
      margin: 0 auto

// Below 960 px: a slight movement in CSS only, and none where the browser does not know it.
// The elements from 960 px on belong to `useHomeParallax`.
@media (max-width: 959.98px) and (prefers-reduced-motion: no-preference)
  @supports (animation-timeline: view())
    .home-vitrine :deep([data-parallax-drift])
      animation: home-vitrine-drift linear both
      animation-timeline: view()

@keyframes home-vitrine-drift
  from
    translate: 0 26px

  to
    translate: 0 -26px
</style>
