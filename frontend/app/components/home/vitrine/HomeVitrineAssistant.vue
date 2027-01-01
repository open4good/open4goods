<script setup lang="ts">
// Assistant of the "Vitrine" home page (GOU-5947): the categories are buttons of the server HTML, and the wizard takes
// their place on the one the visitor clicks. Its code is asked for when the section enters the screen, never before.
import {
  computed,
  nextTick,
  ref,
  shallowRef,
  useTemplateRef,
  type Component,
  type DeepReadonly,
} from 'vue'
import { homeVitrineObject } from '~/utils/home-vitrine-visuals'
import { isRatedVertical } from '~/utils/rated-verticals'
import type { VerticalConfigDto } from '~~/shared/api-client'

const props = defineProps<{
  verticals: readonly DeepReadonly<VerticalConfigDto>[]
}>()

const { t } = useI18n()

const oven = homeVitrineObject('oven')

const categories = computed(() =>
  props.verticals
    .filter(isRatedVertical)
    .map(({ id = '', order, verticalHomeTitle, verticalHomeUrl }) => ({
      id,
      order: order ?? Number.MAX_SAFE_INTEGER,
      title: verticalHomeTitle?.trim() ?? '',
      href: `/${verticalHomeUrl?.trim().replace(/^\/+/, '')}`,
    }))
    .sort((a, b) => a.order - b.order)
)

// Not `defineAsyncComponent`: the code is asked for before the wizard is mounted, and again at the next click after a
// failure.
const wizard = shallowRef<Component>()
let request: Promise<void> | undefined
const loadWizard = () => {
  request ??= import('~/components/nudge-tool/NudgeToolWizard.vue')
    .then(module => {
      wizard.value = module.default
    })
    .catch(error => {
      request = undefined
      throw error
    })
  return request
}

const handleIntersect = (isIntersecting: boolean) => {
  if (isIntersecting) {
    // A failure shows at the click only.
    loadWizard().catch(() => {})
  }
}

// As for the detail of a category, in the wizard. The code may still come later: the next click finds it.
const WIZARD_TIMEOUT_MS = 10000
const waitForWizard = async () => {
  let timer: ReturnType<typeof setTimeout> | undefined
  const timeout = new Promise<boolean>(resolve => {
    timer = setTimeout(() => resolve(false), WIZARD_TIMEOUT_MS)
  })
  const loaded = loadWizard().then(
    () => true,
    () => false
  )
  const isReady = await Promise.race([loaded, timeout])
  clearTimeout(timer)
  return isReady
}

// Whether the visitor scrolls from now on. The opening may itself move the page (scroll anchoring), once it is drawn.
const followScroll = () => {
  let start = window.scrollY
  requestAnimationFrame(() =>
    requestAnimationFrame(() => {
      start = window.scrollY
    })
  )
  return () => Math.abs(window.scrollY - start) > 1
}

const state = ref<'choice' | 'loading' | 'open' | 'failed'>('choice')
const chosenId = ref('')
const keepScroll = ref(false)
const failedCategory = computed(() =>
  state.value === 'failed'
    ? categories.value.find(({ id }) => id === chosenId.value)
    : undefined
)
const place = useTemplateRef<HTMLElement>('place')

const openWizard = async (id: string) => {
  chosenId.value = id
  if (!wizard.value) {
    state.value = 'loading'
    // The button leaves with the others: the focus waits on their place, then the wizard takes it.
    await nextTick()
    place.value?.focus({ preventScroll: true })
    const hasScrolled = followScroll()

    if (!(await waitForWizard())) {
      const hasFocus = document.activeElement === place.value
      state.value = 'failed'
      await nextTick()
      if (hasFocus) {
        place.value
          ?.querySelector<HTMLElement>(`[data-category="${CSS.escape(id)}"]`)
          ?.focus({ preventScroll: true })
      }
      return
    }
    keepScroll.value = hasScrolled()
  }
  state.value = 'open'
}
</script>

<template>
  <section
    v-if="categories.length"
    id="home-assistant"
    v-intersect.once="handleIntersect"
    class="vitrine-assistant"
    :class="{ 'vitrine-assistant--open': state !== 'choice' }"
    aria-labelledby="home-assistant-title"
  >
    <img
      class="vitrine-assistant__oven"
      v-bind="oven"
      sizes="(min-width: 960px) 520px, 230px"
      alt=""
      loading="lazy"
      decoding="async"
      data-parallax="-0.14"
      data-parallax-drift
    />
    <div class="vitrine-assistant__inner">
      <h2 id="home-assistant-title" class="vitrine-assistant__title">
        {{ t('home.assistant.title') }}
      </h2>
      <p class="vitrine-assistant__subtitle">
        {{ t('home.assistant.subtitle') }}
      </p>

      <div ref="place" class="vitrine-assistant__place" tabindex="-1">
        <component
          :is="wizard"
          v-if="state === 'open'"
          placement="home"
          :verticals="verticals"
          :initial-category-id="chosenId"
          initial-category-chosen
          :keep-scroll="keepScroll"
          in-page
        />
        <div v-else-if="state === 'loading'" class="vitrine-assistant__holder">
          <v-progress-circular indeterminate size="48" aria-hidden="true" />
        </div>
        <div
          v-else
          class="vitrine-assistant__choices"
          role="group"
          aria-labelledby="home-assistant-title"
        >
          <v-btn
            v-for="category in categories"
            :key="category.id"
            class="vitrine-assistant__choice"
            variant="outlined"
            rounded="pill"
            height="48"
            :data-category="category.id"
            @click="openWizard(category.id)"
          >
            {{ category.title }}
          </v-btn>
        </div>

        <p class="vitrine-assistant__status" role="status">
          <span v-if="state === 'loading'" class="d-sr-only">
            {{ t('nudge-tool.steps.category.loading') }}
          </span>
          <template v-else-if="failedCategory">
            {{ t('home.assistant.loadError') }}
            <NuxtLink :to="failedCategory.href">{{
              failedCategory.title
            }}</NuxtLink>
          </template>
        </p>
      </div>
    </div>
  </section>
</template>

<style scoped lang="sass">
// Exception of the home page to the charter (docs/design/echelles.md): title sizes, product that overhangs the edge.
.vitrine-assistant
  position: relative
  display: grid
  gap: 60px
  padding: 80px var(--home-vitrine-gutter, 20px) 60px

  &__oven
    width: 230px
    height: auto
    margin: -40px auto -10px -60px
    filter: drop-shadow(0 30px 24px rgba(var(--v-theme-shadow-primary-600), 0.3))

  &__inner
    position: relative
    min-width: 0

  &__title
    margin: 0
    font-size: clamp(32px, 4.4vw, 60px)
    font-weight: 700
    line-height: 1.05
    letter-spacing: -0.02em
    text-wrap: balance

  &__subtitle
    max-width: 44ch
    margin: var(--space-16) 0 28px
    font-size: 19px
    line-height: 1.5

  &__place
    display: grid
    place-content: start stretch

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-focus-ring))
      outline-offset: 2px
      border-radius: var(--radius-card, 16px)

  &__choices
    display: flex
    flex-wrap: wrap
    gap: 10px

  &__choice
    padding-inline: 20px
    border: 2px solid rgb(var(--v-theme-text-primary))
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-primary))
    font-size: 16px
    font-weight: 700
    letter-spacing: normal
    text-transform: none

    &:hover
      background: rgb(var(--v-theme-action-bg))
      color: rgb(var(--v-theme-text-on-action))

  &__holder
    display: grid
    place-items: center
    min-height: inherit
    border: 1px solid rgb(var(--v-theme-border-subtle))
    border-radius: var(--radius-card, 16px)
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-accent))

  &__status
    margin: 0

    &:has(a)
      margin-top: var(--space-16)

    a
      color: rgb(var(--v-theme-text-link))

  // Room of the wizard from the click on: nothing that follows moves, when its code is late or missing as when the
  // questions of the category come. The tallest first question of the nine categories takes 665 px up to 960 px wide
  // and 566 beyond, and about ten more when the steps are animated. The wizard caps itself at the window minus 32 px.
  &--open &__place
    min-height: min(690px, calc(100vh - 32px))

@media (min-width: 960px)
  .vitrine-assistant
    grid-template-columns: minmax(0, 1fr) minmax(0, 1.05fr)
    padding: 90px max(var(--home-vitrine-gutter, 20px), (100% - var(--home-vitrine-width, 1240px)) / 2) 130px

    &__oven
      position: absolute
      bottom: -60px
      left: -150px
      width: 520px
      margin: 0

    &__inner
      grid-column: 2

    &__choice
      font-size: 17px

    // The questions need more than half of the page.
    &--open &__inner
      grid-column: 1 / -1
      width: 100%
      max-width: 960px
      margin-inline: auto

@media (min-width: 961px)
  .vitrine-assistant--open .vitrine-assistant__place
    min-height: min(600px, calc(100vh - 32px))
</style>
