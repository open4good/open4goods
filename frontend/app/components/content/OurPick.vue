<template>
  <ContentCallout variant="our-pick" :title="t('docs.blocks.ourPick.title')">
    <slot />
    <template #footer>{{ t('docs.blocks.ourPick.affiliation') }}</template>
  </ContentCallout>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'

import ContentCallout from './ContentCallout.vue'

/** `::our-pick` block: Nudger's pick, always followed by the affiliation disclosure. */
const { t } = useI18n()
</script>
