<template>
  <component
    :is="resolvedComponent"
    v-bind="resolvedProps"
    class="docs-content-link"
  >
    <slot />
  </component>
</template>

<script setup lang="ts">
import { computed, resolveComponent } from 'vue'

const props = defineProps<{
  href?: string | null
  target?: string | null
  rel?: string | null
  safeLinks?: boolean
}>()

const isExternal = computed(() => {
  const href = props.href ?? ''
  return (
    href.startsWith('http://') ||
    href.startsWith('https://') ||
    href.startsWith('mailto:') ||
    href.startsWith('tel:')
  )
})

// Data file served from `public/`: a router link would look for a page and answer 404 (GOU-5654).
const isDownload = computed(() =>
  /^\/(?!\/).*\.(csv|zip)$/i.test(props.href ?? '')
)

const resolvedComponent = computed(() =>
  isExternal.value || isDownload.value ? 'a' : resolveComponent('NuxtLink')
)

const resolvedProps = computed(() => {
  const href = props.href ?? ''

  if (isExternal.value) {
    return {
      href,
      target: props.safeLinks ? '_blank' : (props.target ?? undefined),
      rel: props.safeLinks ? 'noopener noreferrer' : (props.rel ?? undefined),
    }
  }

  if (isDownload.value) {
    return { href, download: '' }
  }

  return {
    to: href,
  }
})
</script>
