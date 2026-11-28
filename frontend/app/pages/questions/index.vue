<template>
  <QuestionHub />
</template>

<script setup lang="ts">
import QuestionHub from '~/components/questions/QuestionHub.vue'

/** Global hub of the published visitor questions (ADR 0023). */
definePageMeta({ name: 'questions-hub' })
</script>
