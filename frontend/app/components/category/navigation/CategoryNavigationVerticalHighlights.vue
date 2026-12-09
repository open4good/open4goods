<template>
  <section v-if="linkedVerticals.length" class="category-navigation-verticals">
    <v-container class="py-12 px-4" max-width="xl">
      <header class="category-navigation-verticals__header">
        <p class="text-body-small text-primary mb-2">
          {{ t('categories.navigation.verticals.eyebrow') }}
        </p>
        <h2 class="text-headline-small font-weight-bold mb-2">
          {{ t('categories.navigation.verticals.title') }}
        </h2>
        <p class="text-body-medium text-text-neutral-secondary mb-0">
          {{ t('categories.navigation.verticals.subtitle') }}
        </p>
      </header>

      <v-row :gap="24" align="stretch">
        <v-col
          v-for="verticalCategory in linkedVerticals"
          :key="
            verticalCategory.path ??
            verticalCategory.slug ??
            verticalCategory.googleCategoryId
          "
          cols="12"
          md="6"
          lg="4"
        >
          <article class="category-navigation-verticals__card">
            <v-hover v-slot="{ isHovering, props: hoverProps }">
              <v-card
                v-bind="hoverProps"
                class="category-navigation-verticals__sheet"
                :class="{
                  'category-navigation-verticals__sheet--hover': isHovering,
                }"
                rounded="lg"
                :elevation="isHovering ? 4 : 0"
              >
                <div class="category-navigation-verticals__media">
                  <v-img
                    v-if="verticalCategory.vertical?.imageLarge"
                    :src="verticalCategory.vertical.imageLarge"
                    :alt="
                      verticalCategory.vertical?.verticalHomeTitle ??
                      verticalCategory.title ??
                      ''
                    "
                    cover
                  />
                  <div
                    v-else
                    class="category-navigation-verticals__media-placeholder"
                  >
                    <v-icon icon="mdi-image-outline" size="36" />
                  </div>
                </div>

                <div class="category-navigation-verticals__content">
                  <div class="category-navigation-verticals__text">
                    <h3 class="text-title-large font-weight-semibold mb-0">
                      <NuxtLink
                        :to="verticalRoute(verticalCategory)"
                        class="category-navigation-verticals__title-link"
                      >
                        {{
                          verticalCategory.vertical?.verticalHomeTitle ??
                          verticalCategory.title
                        }}
                      </NuxtLink>
                    </h3>
                    <CategoryNavigationSubcategoryChips
                      :subcategories="
                        verticalCategory.vertical?.subCategories ?? []
                      "
                      :parent-url="
                        verticalCategory.vertical?.verticalHomeUrl
                          ? `/${verticalCategory.vertical.verticalHomeUrl}`
                          : null
                      "
                      :max="3"
                    />
                    <div
                      v-if="guidesForVertical(verticalCategory).length"
                      class="category-navigation-verticals__guides"
                    >
                      <v-chip
                        v-for="guide in guidesForVertical(verticalCategory)"
                        :key="guide.path"
                        :to="guidePublicUrl(verticalCategory, guide)"
                        size="small"
                        :variant="designV1Enabled ? 'outlined' : 'tonal'"
                        :color="designV1Enabled ? 'text-link' : 'secondary'"
                        prepend-icon="mdi-book-open-outline"
                        class="category-navigation-verticals__guide-chip"
                        @click.stop
                      >
                        {{ guide.title }}
                      </v-chip>
                    </div>
                  </div>
                  <v-icon
                    icon="mdi-arrow-right"
                    size="20"
                    class="category-navigation-verticals__icon"
                    aria-hidden="true"
                  />
                </div>
              </v-card>
            </v-hover>
          </article>
        </v-col>
      </v-row>
    </v-container>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { GoogleCategoryDto } from '~~/shared/api-client'
import { useI18n } from 'vue-i18n'
import CategoryNavigationSubcategoryChips from '~/components/category/navigation/CategoryNavigationSubcategoryChips.vue'
import type { DocsDoc } from '~/composables/useDocsContent'

const { verticals, guidesMap = new Map<string, DocsDoc[]>() } = defineProps<{
  verticals: GoogleCategoryDto[]
  guidesMap?: Map<string, DocsDoc[]>
}>()

const { t } = useI18n()
// DA v1 only (designV1Enabled): role colours that differ from today's, flag off renders as before.
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

const linkedVerticals = computed(() =>
  verticals
    .filter(verticalCategory =>
      Boolean(verticalCategory.vertical?.verticalHomeUrl?.trim())
    )
    .slice(0, 6)
)

const verticalRoute = (verticalCategory: GoogleCategoryDto) => {
  const url = verticalCategory.vertical?.verticalHomeUrl?.trim()
  if (!url) {
    return '/'
  }

  return url.startsWith('/') ? url : `/${url}`
}

const guidesForVertical = (verticalCategory: GoogleCategoryDto): DocsDoc[] => {
  const verticalId = verticalCategory.vertical?.id?.trim()
  if (!verticalId) return []
  return guidesMap.get(verticalId) ?? []
}

const guidePublicUrl = (
  verticalCategory: GoogleCategoryDto,
  guide: DocsDoc
): string => {
  const homeUrl = verticalCategory.vertical?.verticalHomeUrl?.trim()
  const segments = guide.path.split('/').filter(Boolean)
  const guideSlug = segments[segments.length - 1] ?? ''
  if (!homeUrl || !guideSlug) return '/'
  const base = homeUrl.startsWith('/') ? homeUrl : `/${homeUrl}`
  return `${base}/${guideSlug}`
}
</script>

<style scoped>
.category-navigation-verticals {
  background: rgba(var(--v-theme-surface-sunken), 0.55);
}

.category-navigation-verticals__header {
  max-width: 760px;
  margin-bottom: var(--space-32);
}

.category-navigation-verticals__card {
  height: 100%;
  container: verticals-card / inline-size;
}

.category-navigation-verticals__sheet {
  position: relative;
  display: flex;
  height: 100%;
  min-height: 132px;
  background: rgb(var(--v-theme-surface-page));
  border: 1px solid rgba(var(--v-theme-border-subtle), 0.18);
  overflow: hidden;
  text-decoration: none;
  color: rgb(var(--v-theme-text-primary));
  transition:
    transform var(--duration-medium) var(--ease-standard),
    border-color var(--duration-medium) var(--ease-standard),
    box-shadow var(--duration-medium) var(--ease-standard);
}

/* One link per card (GOU-3580): the title link covers the card, the chip links
   stay above it. A card rendered as a link would nest anchors, which the HTML
   parser splits into empty duplicate links. */
.category-navigation-verticals__title-link {
  color: inherit;
  text-decoration: none;
  hyphens: auto;
}

.category-navigation-verticals__title-link::after {
  content: '';
  position: absolute;
  inset: 0;
}

.category-navigation-verticals__title-link:focus-visible {
  outline: none;
}

.category-navigation-verticals__sheet:has(
  .category-navigation-verticals__title-link:focus-visible
) {
  outline: 2px solid rgb(var(--v-theme-primary));
  outline-offset: 2px;
}

.category-navigation-verticals__text :deep(.v-chip) {
  position: relative;
  z-index: 1;
}

.category-navigation-verticals__sheet--hover {
  transform: translateY(-3px);
  border-color: rgba(var(--v-theme-primary), 0.35);
}

.category-navigation-verticals__media {
  position: relative;
  /* Mobile width on every screen: in the three-column grid, 132px left about
     100px to the title and chips. */
  width: 108px;
  flex: 0 0 108px;
  overflow: hidden;
}

.category-navigation-verticals__media-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(var(--v-theme-surface-primary-080), 0.6);
}

.category-navigation-verticals__content {
  padding: var(--space-16);
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-16);
  flex: 1;
  min-width: 0;
}

.category-navigation-verticals__text {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
}

.category-navigation-verticals__icon {
  color: rgb(var(--v-theme-action-secondary));
  flex: 0 0 auto;
}

.category-navigation-verticals__guides {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
  margin-top: var(--space-8);
}

.category-navigation-verticals__guide-chip {
  text-decoration: none;
  /* Long guide titles wrap inside the card instead of being cut by its edge. */
  max-width: 100%;
  height: auto;
  min-height: var(--v-chip-height);
  padding-block: var(--space-4);
  white-space: normal;
}

/* Narrow card (three per row, GOU-3951): beside a 108px media the text column
   kept about 125px and the titles broke inside words. The media goes above the
   text. The 390px mobile card (358px wide) keeps the media on the left. */
@container verticals-card (width < 340px) {
  .category-navigation-verticals__sheet {
    flex-direction: column;
  }

  .category-navigation-verticals__media {
    width: 100%;
    height: 140px;
    flex: 0 0 auto;
  }

  .category-navigation-verticals__content {
    flex: 1 1 auto;
  }
}

@media (max-width: 599px) {
  .category-navigation-verticals__sheet {
    min-height: 112px;
  }
}
</style>
