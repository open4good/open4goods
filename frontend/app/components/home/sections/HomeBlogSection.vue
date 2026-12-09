<script setup lang="ts">
import { computed, toRefs, ref } from 'vue'

interface BlogItem {
  title?: string | null
  summary?: string | null
  formattedDate?: string
  image?: string | null
  link: string
  hasImage: boolean
}

const props = defineProps<{
  loading: boolean
  items: BlogItem[]
  reveal?: boolean
}>()

const { loading, items, reveal } = toRefs(props)
const isVisible = computed(() => Boolean(reveal?.value))

const { t } = useI18n()
// DA v1 only (designV1Enabled): gradient.end as text is 2.65:1 (light), 2.07:1 (dark) → `text.link`. Inline style
// rather than a `.v-theme--nudger-v1, .v-theme--dark-v1` rule, which every scoped block repeats with its attribute
// (CSS budget, GOU-3957); the scoped colour would outrank Vuetify's utility class.
const linkLabelStyle =
  useRuntimeConfig().public.designV1Enabled === true
    ? { color: 'rgb(var(--v-theme-text-link))' }
    : undefined
const localePath = useLocalePath()

const fallbackIconSize = 48

const unlockedCards = ref(new Set<number>())

const unlockCard = (index: number) => {
  if (unlockedCards.value.has(index)) {
    return
  }

  const next = new Set(unlockedCards.value)
  next.add(index)
  unlockedCards.value = next
}

const isCardUnlocked = (index: number) => unlockedCards.value.has(index)

const resolveCardStyle = (index: number) => {
  if (index !== 2) {
    return undefined
  }

  return {
    '--tilt-default-angle': '2.6deg',
    '--tilt-default-offset': '0px',
  } as Record<string, string>
}
</script>

<template>
  <section class="home-section home-blog" aria-labelledby="home-blog-title">
    <v-container fluid class="home-section__container">
      <div
        class="home-section__inner home-reveal-group d-flex flex-column ga-3 mx-auto"
        style="max-width: 1180px"
        :class="{ 'is-ready': true, 'is-visible': isVisible }"
      >
        <h2
          id="home-blog-title"
          class="home-hero__subtitle home-reveal-item ma-0"
        >
          {{ t('home.blog.title') }}
        </h2>
        <p class="home-section__subtitle text-center home-reveal-item ma-0">
          {{ t('home.blog.subtitle') }}
        </p>
        <v-btn
          class="home-section__cta nudger_degrade-defaut mx-auto home-reveal-item"
          :to="localePath({ name: 'blog' })"
          color="primary"
          variant="tonal"
          size="large"
          :style="{ '--reveal-delay': '120ms' }"
        >
          {{ t('home.blog.cta') }}
        </v-btn>

        <div
          v-if="loading"
          class="home-blog__skeletons d-grid ga-6"
          style="grid-template-columns: repeat(auto-fit, minmax(240px, 1fr))"
        >
          <v-skeleton-loader
            v-for="index in 3"
            :key="`blog-skeleton-${index}`"
            type="image, article"
            class="rounded-xl"
          />
        </div>
        <template v-else>
          <v-row v-if="items.length" class="home-blog__grid" align="stretch">
            <v-col
              v-for="(article, index) in items"
              :key="article.link"
              cols="12"
              sm="6"
              md="4"
              class="d-flex home-reveal-item home-reveal-item--blur"
              :style="{ '--reveal-delay': `${240 + index * 90}ms` }"
            >
              <NuxtLink
                :to="article.link"
                class="home-blog__item text-decoration-none d-flex flex-grow-1"
              >
                <article
                  class="home-blog__card d-flex flex-column flex-grow-1 rounded-xl overflow-hidden"
                  :class="{
                    'home-tilt-lock': index === 2,
                    'home-tilt-lock--unlocked':
                      index === 2 && isCardUnlocked(index),
                  }"
                  :style="resolveCardStyle(index)"
                  @pointerenter="unlockCard(index)"
                  @focusin="unlockCard(index)"
                >
                  <div class="home-blog__media" aria-hidden="true">
                    <v-img
                      v-if="article.hasImage"
                      :src="article.image ?? undefined"
                      :alt="article.title ?? ''"
                      cover
                    />
                    <div v-else class="home-blog__placeholder">
                      <v-icon
                        icon="mdi-post-outline"
                        :size="fallbackIconSize"
                      />
                    </div>
                  </div>
                  <div class="d-flex flex-column ga-2 pa-6">
                    <p class="home-blog__date ma-0">
                      {{ article.formattedDate }}
                    </p>
                    <h3 class="home-blog__title ma-0">{{ article.title }}</h3>
                    <p class="home-blog__summary ma-0">{{ article.summary }}</p>
                    <span
                      class="home-blog__link-label mt-auto font-weight-bold"
                      :style="linkLabelStyle"
                      >{{ t('home.blog.readMore') }}</span
                    >
                  </div>
                </article>
              </NuxtLink>
            </v-col>
          </v-row>

          <v-alert
            v-else
            type="info"
            variant="tonal"
            border="start"
            class="home-blog__empty"
          >
            {{ t('home.blog.emptyState') }}
          </v-alert>
        </template>
      </div>
    </v-container>
  </section>
</template>

<style scoped lang="sass">
.home-section
  padding-block: clamp(1.5rem, 3vw, 2.75rem)
  background: rgb(var(--v-theme-surface-page))

.home-section__container
  padding-inline: 0

// .home-section__inner styles now handled by utility classes: d-flex flex-column ga-3 mx-auto + inline style

.home-section__header
  max-width: 760px
  display: flex
  flex-direction: column
  gap: var(--space-12)

.home-section__cta
  align-self: flex-start
  margin-top: var(--space-4)
  border-radius: var(--radius-pill, 999px)
  font-weight: 600

.home-section__subtitle
  margin: 0
  color: rgb(var(--v-theme-text-secondary))

// .home-blog__skeletons and .home-blog__skeleton styles now handled by utility classes: d-grid ga-6 rounded-xl + inline style



.home-blog__grid
  --v-gutter-x: clamp(1.5rem, 4vw, 2.5rem)
  --v-gutter-y: clamp(1.5rem, 4vw, 2.5rem)

.home-blog__col
  display: flex

.home-blog__item
  // text-decoration-none d-flex flex-grow-1 now handled by utility classes
  color: inherit

.home-blog__card
  // d-flex flex-column flex-grow-1 rounded-xl overflow-hidden now handled by utility classes
  height: 100%
  background: rgba(var(--v-theme-surface-page), 0.96)
  border: 1px solid rgba(var(--v-theme-border-subtle), 0.28)
  box-shadow: var(--shadow-1, 0 18px 28px rgba(var(--v-theme-shadow-primary-600), 0.12))
  transition: transform var(--duration-medium) var(--ease-standard), box-shadow var(--duration-medium) var(--ease-standard)

.home-blog__item:hover .home-blog__card
  transform: translateY(-6px)
  box-shadow: var(--shadow-2, 0 26px 40px rgba(var(--v-theme-shadow-primary-600), 0.16))

.home-blog__media
  position: relative
  aspect-ratio: 16 / 9
  background: rgba(var(--v-theme-surface-band), 0.8)

.home-blog__media :deep(.v-img)
  width: 100%
  height: 100%
  object-fit: cover

.home-blog__placeholder
  width: 100%
  height: 100%
  display: flex
  align-items: center
  justify-content: center
  color: rgba(var(--v-theme-hero-gradient-start), 0.7)

// .home-blog__content styles now handled by utility classes: d-flex flex-column ga-2 pa-6

.home-blog__date
  // margin now handled by utility class: ma-0
  font-size: 0.95rem
  color: rgb(var(--v-theme-text-secondary))

.home-blog__title
  // margin now handled by utility class: ma-0
  font-size: 1.25rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.home-blog__summary
  // margin now handled by utility class: ma-0
  color: rgb(var(--v-theme-text-secondary))

.home-blog__link-label
  // mt-auto font-weight-bold now handled by utility classes
  color: rgba(var(--v-theme-hero-gradient-end), 0.95)

// DA v1 (GOU-3893): the gradient end is a fill, not text (2.1:1 in dark A); the label reads as a link.
.v-theme--nudger-v1 .home-blog__link-label,
.v-theme--dark-v1 .home-blog__link-label
  color: rgb(var(--v-theme-text-link))

.home-blog__empty
  border-radius: var(--radius-card, clamp(1.25rem, 3vw, 1.75rem))
</style>
