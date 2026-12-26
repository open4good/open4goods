<script setup lang="ts">
// Section of the assistant on the home page (DA phase 4, lot 7b, GOU-4982): heading and sentence in the server
// HTML, then the wizard, whose code and data are requested once its place enters the screen, never before.
import { defineAsyncComponent, h, ref, type DeepReadonly } from 'vue'
import type { VerticalConfigDto } from '~~/shared/api-client'

defineProps<{
  verticals: readonly DeepReadonly<VerticalConfigDto>[]
}>()

const WizardHolder = () =>
  h('div', { class: 'home-assistant__holder', 'aria-hidden': 'true' })

// `suspensible: false`: inside the page <Suspense>, Vue would ignore the holder while the chunk loads.
const NudgeToolWizard = defineAsyncComponent({
  loader: () => import('~/components/nudge-tool/NudgeToolWizard.vue'),
  loadingComponent: WizardHolder,
  delay: 0,
  suspensible: false,
})

const { t } = useI18n()

const isWizardReached = ref(false)

const handleIntersect = (isIntersecting: boolean) => {
  if (isIntersecting) {
    isWizardReached.value = true
  }
}
</script>

<template>
  <section
    id="home-assistant"
    class="home-assistant"
    aria-labelledby="home-assistant-title"
  >
    <div class="home-assistant__inner">
      <h2 id="home-assistant-title" class="home-assistant__title">
        {{ t('home.assistant.title') }}
      </h2>
      <p class="home-assistant__subtitle">
        {{ t('home.assistant.subtitle') }}
      </p>
      <div v-intersect.once="handleIntersect" class="home-assistant__slot">
        <NudgeToolWizard
          v-if="isWizardReached"
          placement="home"
          :verticals="verticals"
          in-page
        />
        <WizardHolder v-else />
      </div>
    </div>
  </section>
</template>

<style scoped lang="sass">
.home-assistant
  padding: var(--space-32) var(--space-16)

  &__inner
    max-width: 960px
    margin-inline: auto

  &__title
    margin: 0

  &__subtitle
    margin: var(--space-4) 0 var(--space-16)
    color: rgb(var(--v-theme-text-secondary))

  // Room of the wizard on its first step, so that nothing moves when it comes: 591 px measured at 320 px, 569 at 360,
  // 542 at 390, 506 to 534 up to 1144, 300 beyond (`useDisplay().mobile`). It caps itself at the window minus 32 px.
  &__slot
    display: grid
    align-items: start
    min-height: min(592px, calc(100vh - 32px))

  &__holder
    border: 1px solid rgb(var(--v-theme-border-subtle))
    border-radius: var(--radius-card, 16px)
    background: rgb(var(--v-theme-surface-card))
    align-self: stretch

@media (min-width: 360px)
  .home-assistant__slot
    min-height: min(570px, calc(100vh - 32px))

@media (min-width: 390px)
  .home-assistant__slot
    min-height: min(544px, calc(100vh - 32px))

@media (min-width: 1145px)
  .home-assistant__slot
    min-height: 300px
</style>
