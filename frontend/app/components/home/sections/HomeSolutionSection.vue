<script setup lang="ts">
import { computed, ref } from 'vue'
import NudgerCard from '~/components/shared/cards/NudgerCard.vue'

const solutionImageSrc = '/homepage/gain/nudger-screaming.webp'

type SolutionBenefit = {
  icon: string
  label: string
  description: string
}

const props = defineProps<{
  benefits: SolutionBenefit[]
  reveal?: boolean
  // The section starts in the first screen (home page v2, GOU-4978): its image, then the largest element at
  // 1440 px, loads at once and keeps its room (1024 x 1536 file).
  priorityImage?: boolean
}>()

const { t } = useI18n()

const sectionTitle = computed(() => t('home.solution.title'))
const sectionDescription = computed(() => t('home.solution.description'))
const isVisible = computed(() => Boolean(props.reveal))
const isImageTiltUnlocked = ref(false)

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
        <v-col cols="12" md="8" class="d-flex flex-column ga-3">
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
              md="6"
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
        <v-col cols="12" md="4" class="home-solution__visual">
          <div
            class="home-solution__image-wrapper"
            @pointerenter="unlockImageTilt"
          >
            <img
              :src="solutionImageSrc"
              :alt="sectionTitle"
              class="home-solution__image home-tilt-lock"
              :class="{ 'home-tilt-lock--unlocked': isImageTiltUnlocked }"
              :loading="priorityImage ? 'eager' : 'lazy'"
              :fetchpriority="priorityImage ? 'high' : undefined"
              :width="priorityImage ? 1024 : undefined"
              :height="priorityImage ? 1536 : undefined"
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

@media (max-width: 599px)
  .home-solution__item

    flex-direction: column
    text-align: center
    align-items: center
  .home-solution__texts
    align-items: center
</style>
