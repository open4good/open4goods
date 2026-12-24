<template>
  <section class="refine-fold">
    <h3 class="refine-fold__title">
      <button
        ref="button"
        type="button"
        class="refine-fold__button"
        :aria-expanded="open"
        :aria-controls="bodyId"
        :data-testid="testid"
        @click="open = !open"
      >
        <span>{{ title }}</span>
        <v-icon
          :icon="open ? 'mdi-chevron-up' : 'mdi-chevron-down'"
          size="20"
          aria-hidden="true"
        />
      </button>
    </h3>
    <div :id="bodyId">
      <div v-if="open" class="refine-fold__body">
        <slot v-if="ready" />
        <v-skeleton-loader v-else type="list-item-two-line" />
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
defineProps<{
  title: string
  /** Whether the values of the filters are there: they come with the list, after the first render. */
  ready: boolean
  testid: string
}>()

const open = defineModel<boolean>({ required: true })
const button = ref<HTMLButtonElement | null>(null)
const bodyId = useId()

defineExpose({
  focus: () => {
    button.value?.scrollIntoView({ block: 'nearest' })
    button.value?.focus()
  },
})
</script>

<style scoped lang="sass">
.refine-fold
  &__title
    margin: 0

  &__button
    display: flex
    align-items: center
    justify-content: space-between
    gap: var(--space-8)
    width: 100%
    min-height: 2.75rem
    padding: 0
    border: 0
    border-radius: var(--radius-control)
    background: none
    color: rgb(var(--v-theme-text-primary))
    font-size: 0.9375rem
    font-weight: 700
    line-height: 1.35
    text-align: start
    cursor: pointer

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-focus-ring))
      outline-offset: 2px

  &__body
    display: flex
    flex-direction: column
    gap: var(--space-16)
    padding-block: var(--space-4) var(--space-12)
</style>
