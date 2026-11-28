<template>
  <v-card
    class="question-waiting text-center pa-6"
    rounded="xl"
    elevation="2"
    data-test="question-waiting"
  >
    <div class="question-waiting__orb mx-auto mb-4" aria-hidden="true">
      <v-icon :icon="icon" size="40" color="primary" />
    </div>
    <h2 class="text-h6 mb-2">{{ title }}</h2>
    <p class="text-body-2 text-medium-emphasis mb-4">{{ subtitle }}</p>
    <v-progress-linear
      indeterminate
      rounded
      color="primary"
      height="6"
      :aria-label="title"
    />
    <p
      v-if="messages.length"
      class="question-waiting__message text-body-2 mt-4"
      aria-live="polite"
      data-test="question-waiting-message"
    >
      {{ messages[index] }}
    </p>
  </v-card>
</template>

<script setup lang="ts">
const ROTATION_MS = 4000

const props = withDefaults(
  defineProps<{
    title: string
    subtitle: string
    messages?: string[]
    icon?: string
  }>(),
  { messages: () => [], icon: 'mdi-lightbulb-on-outline' }
)

const index = ref(0)
let timer: ReturnType<typeof setInterval> | undefined

onMounted(() => {
  timer = setInterval(() => {
    index.value = (index.value + 1) % Math.max(props.messages.length, 1)
  }, ROTATION_MS)
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped lang="sass">
.question-waiting
  max-width: 560px
  margin-inline: auto

  &__orb
    width: 72px
    height: 72px
    border-radius: 50%
    display: grid
    place-items: center
    background: rgb(var(--v-theme-surface-primary-100))
    animation: question-pulse 2s ease-in-out infinite

  &__message
    min-height: 1.5em

@keyframes question-pulse
  0%, 100%
    box-shadow: 0 0 0 0 rgba(var(--v-theme-shadow-primary-600), 0.35)
  50%
    box-shadow: 0 0 0 16px rgba(var(--v-theme-shadow-primary-600), 0)

@media (prefers-reduced-motion: reduce)
  .question-waiting__orb
    animation: none
</style>
