<script setup lang="ts">
import { defineAsyncComponent } from 'vue'

definePageMeta({ lazy: true })

const CmsFullPageRenderer = defineAsyncComponent(
  () => import('~/components/cms/CmsFullPageRenderer.vue')
)
</script>

<template>
  <CmsFullPageRenderer page-id="webpages:default:legal-notice:WebHome" flat />
</template>
