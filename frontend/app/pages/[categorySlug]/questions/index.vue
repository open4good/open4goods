<template>
  <QuestionHub :vertical-id="verticalId" />
</template>

<script setup lang="ts">
import { computed } from 'vue'

import QuestionHub from '~/components/questions/QuestionHub.vue'

/** Hub of the published visitor questions of one vertical (ADR 0023). */
definePageMeta({ name: 'questions-vertical-hub' })

const route = useRoute()
const verticalId = computed(() => String(route.params.categorySlug ?? ''))
</script>
