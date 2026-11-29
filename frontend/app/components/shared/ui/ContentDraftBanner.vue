<script setup lang="ts">
/**
 * Banner of a draft served for review on beta (`draft: true` with NUXT_BLOG_SHOW_DRAFTS=true): blog
 * posts and guides. The caller passes the translated message.
 */
defineProps<{
  message: string
}>()
</script>

<template>
  <v-alert type="warning" variant="tonal" role="status">
    {{ message }}
  </v-alert>
</template>
