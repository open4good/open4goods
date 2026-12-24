<template>
  <div class="nudge-step-loading">
    <v-progress-circular
      v-if="!failed"
      indeterminate
      size="48"
      class="nudge-step-loading__spinner"
      aria-hidden="true"
    />
    <template v-else>
      <p class="nudge-step-loading__error">
        {{ $t('nudge-tool.steps.category.error') }}
      </p>
      <v-btn color="primary" variant="flat" @click="emit('retry')">
        {{ $t('nudge-tool.actions.retry') }}
      </v-btn>
    </template>
  </div>
</template>

<script setup lang="ts">
// Between the choice of a category and its first question, whose list comes with the detail of the category (GOU-4982).
// Shown at the click, at the height of a question, so that the page does not move later.
defineProps<{ failed?: boolean }>()

const emit = defineEmits<{ (event: 'retry'): void }>()
</script>

<style scoped lang="scss">
.nudge-step-loading {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 16px;
  min-height: 200px;

  &__spinner {
    color: rgb(var(--v-theme-text-accent));
  }

  &__error {
    margin: 0;
    color: rgb(var(--v-theme-state-error-text));
    font-weight: 600;
    text-align: center;
  }
}
</style>
