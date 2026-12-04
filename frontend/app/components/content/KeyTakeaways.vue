<template>
  <ContentCallout
    variant="key-takeaways"
    :title="t('docs.blocks.keyTakeaways.title')"
  >
    <slot />
  </ContentCallout>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'

import ContentCallout from './ContentCallout.vue'

/** `::key-takeaways` block: the 3 or 4 points to remember, as a Markdown list. */
const { t } = useI18n()
</script>
