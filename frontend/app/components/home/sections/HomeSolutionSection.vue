<script setup lang="ts">
import { computed, ref } from 'vue'
import { useTheme } from 'vuetify'
import NudgerCard from '~/components/shared/cards/NudgerCard.vue'
import { themePreferenceFromVuetifyName } from '~~/shared/constants/theme'

const solutionImageSrc = '/homepage/gain/nudger-screaming.webp'

type SolutionBenefit = {
  icon: string
  label: string
  description: string
}

const props = defineProps<{
  benefits: SolutionBenefit[]
  reveal?: boolean
  // Home page v2: its own title, and a capture of a product page instead of the photo (GOU-4982). The section
  // starts in the first screen at 1440 px (GOU-4978): the capture loads at once and keeps its room.
  v2?: boolean
}>()

const { t } = useI18n()

const sectionTitle = computed(() =>
  t(props.v2 ? 'home.solution.v2.title' : 'home.solution.title')
)
const sectionDescription = computed(() => t('home.solution.description'))
const isVisible = computed(() => Boolean(props.reveal))
const isImageTiltUnlocked = ref(false)

// Title and verdict of a public product page, 340 x 384 px, without price nor merchant. One image in the colours of
// the page theme: a hidden second one would download too.
const theme = useTheme()
const captureUrl = computed(
  () =>
    `/homepage/gain/nudger-verdict-${themePreferenceFromVuetifyName(theme.global.name.value)}`
)

const unlockImageTilt = () => {
  if (isImageTiltUnlocked.value) {
    return
  }

  isImageTiltUnlocked.value = true
}
</script>

<template>
  <section
    id="home-solution"
    class="home-solution"
    aria-labelledby="home-solution-title"
  >
    <div
      class="home-solution__inner mx-auto px-4 w-100"
      style="max-width: 1100px"
    >
      <v-row
        class="home-solution__layout"
        align="center"
        justify="space-between"
      >
        <v-col
          cols="12"
          :md="v2 ? 7 : 8"
          :lg="v2 ? 8 : undefined"
          class="d-flex flex-column ga-3"
        >
          <header class="d-flex flex-column ga-2">
            <h2 id="home-solution-title">{{ sectionTitle }}</h2>
            <p class="home-section__subtitle subtitle-text ma-0">
              {{ sectionDescription }}
            </p>
          </header>
          <v-row
            class="home-solution__list home-reveal-group"
            :class="{ 'is-ready': true, 'is-visible': isVisible }"
            density="comfortable"
            align="stretch"
          >
            <v-col
              v-for="(item, index) in props.benefits"
              :key="item.label"
              cols="12"
              :md="v2 ? 12 : 6"
              :lg="v2 ? 6 : undefined"
            >
              <NudgerCard
                class="home-solution__item home-hover-card home-reveal-item d-flex align-center ga-4 w-100 h-100"
                base-radius="24px"
                background="rgb(var(--v-theme-surface))"
                :shadow="true"
                :style="{
                  '--reveal-delay': `${index * 90}ms`,
                  border: '1px solid rgba(var(--v-theme-border-subtle), 0.7)',
                }"
              >
                <v-avatar
                  class="home-solution__icon"
                  size="60"
                  color="surface-primary-120"
                >
                  <v-icon
                    :icon="item.icon"
                    size="32"
                    color="action-secondary"
                    aria-hidden="true"
                  />
                </v-avatar>
                <div class="home-solution__texts d-flex flex-column ga-1">
                  <p class="home-solution__label ma-0 font-weight-bold">
                    {{ item.label }}
                  </p>
                  <p class="home-solution__description ma-0">
                    {{ item.description }}
                  </p>
                </div>
              </NudgerCard>
            </v-col>
          </v-row>
        </v-col>
        <!-- From 840 to 1144 px: a wider column, or the text of the capture is too small, and one card per row. -->
        <v-col v-if="v2" cols="12" md="5" lg="4">
          <img
            :src="`${captureUrl}-1x.webp`"
            :srcset="`${captureUrl}-1x.webp 1x, ${captureUrl}-2x.webp 2x`"
            :alt="t('home.solution.v2.imageAlt')"
            class="home-solution__capture"
            width="340"
            height="384"
            loading="eager"
            fetchpriority="high"
            decoding="async"
          />
        </v-col>
        <v-col v-else cols="12" md="4" class="home-solution__visual">
          <div
            class="home-solution__image-wrapper"
            @pointerenter="unlockImageTilt"
          >
            <img
              :src="solutionImageSrc"
              :alt="sectionTitle"
              class="home-solution__image home-tilt-lock"
              :class="{ 'home-tilt-lock--unlocked': isImageTiltUnlocked }"
              loading="lazy"
              decoding="async"
            />
          </div>
        </v-col>
      </v-row>
    </div>
  </section>
</template>

<style scoped lang="sass">
// .home-solution__col styles now handled by utility classes: d-flex flex-column ga-3

.home-section
  padding-block: clamp(1.5rem, 3vw, 2.75rem)


.home-solution__list
  margin: 0
  padding: 0
  row-gap: clamp(1rem, 2.5vw, 1.5rem)



.home-solution__item
  // d-flex align-center ga-4 w-100 now handled by utility classes

.home-solution__item::after
  display: none

.home-solution__icon
  font-size: clamp(1.65rem, 5vw, 2rem)
  color: rgb(var(--v-theme-action-secondary))
  transition: transform var(--duration-long) var(--ease-standard)

.home-solution__item:hover .home-solution__icon
  transform: scale(1.1) rotate(5deg)

.home-solution
  display: flex;
  flex-direction: column;
  gap: clamp(0.875rem, 2vw, 1.25rem);

// .home-section__header styles now handled by utility classes: d-flex flex-column ga-2

// .home-solution__texts styles now handled by utility classes: d-flex flex-column ga-1

.home-solution__description
  // margin now handled by utility class: ma-0
  color: rgb(var(--v-theme-text-secondary))
  font-size: 0.95rem

.home-solution__label
  // margin, font-weight now handled by utility classes: ma-0 font-weight-bold
  font-size: clamp(1.05rem, 2.4vw, 1.25rem)
  color: rgb(var(--v-theme-text-primary))

.home-solution__image
  position: relative
  z-index: 1
  width: min(66%, 320px)
  height: auto
  display: block
  margin-inline: auto
  --tilt-default-angle: 7deg

// Shown at its own size, up to the width of the column.
.home-solution__capture
  display: block
  max-width: 100%
  height: auto
  margin-inline: auto
  border-radius: var(--radius-card, 16px)
  box-shadow: var(--shadow-1, 0 4px 12px rgba(var(--v-theme-shadow-primary-600), 0.05))

@media (max-width: 599px)
  .home-solution__item

    flex-direction: column
    text-align: center
    align-items: center
  .home-solution__texts
    align-items: center
</style>
