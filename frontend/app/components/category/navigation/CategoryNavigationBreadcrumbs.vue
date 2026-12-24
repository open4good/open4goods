<template>
  <nav
    v-if="breadcrumbItems.length"
    class="category-navigation-breadcrumbs"
    :class="`category-navigation-breadcrumbs--${variant}`"
    :aria-label="ariaLabel"
  >
    <ol class="category-navigation-breadcrumbs__list">
      <li
        v-for="(item, index) in breadcrumbItems"
        :key="`${item.title}-${index}`"
        class="category-navigation-breadcrumbs__item"
      >
        <NuxtLink
          v-if="item.type === 'internal'"
          :to="item.to"
          class="category-navigation-breadcrumbs__link category-navigation-breadcrumbs__link--interactive"
        >
          <span class="category-navigation-breadcrumbs__label">{{
            item.title
          }}</span>
        </NuxtLink>

        <a
          v-else-if="item.type === 'external'"
          :href="item.href"
          rel="noopener noreferrer"
          class="category-navigation-breadcrumbs__link category-navigation-breadcrumbs__link--interactive"
        >
          <span class="category-navigation-breadcrumbs__label">{{
            item.title
          }}</span>
        </a>

        <span
          v-else
          class="category-navigation-breadcrumbs__link category-navigation-breadcrumbs__link--current"
          aria-current="page"
        >
          <span class="category-navigation-breadcrumbs__label">{{
            item.title
          }}</span>
        </span>

        <span
          v-if="variant === 'inline' && index < breadcrumbItems.length - 1"
          class="category-navigation-breadcrumbs__divider"
          aria-hidden="true"
        >
          {{ separator }}
        </span>
      </li>
    </ol>
  </nav>
</template>

<script setup lang="ts">
import { computed } from 'vue'

interface BreadcrumbItem {
  title: string
  link?: string
}

type BreadcrumbRenderItem =
  | { title: string; type: 'current' }
  | { title: string; type: 'external'; href: string }
  | { title: string; type: 'internal'; to: string }

const props = withDefaults(
  defineProps<{
    items: BreadcrumbItem[]
    ariaLabel: string
    variant?: 'inline' | 'pills'
    separator?: string
    // The trail stops at the parent of the page (guides): its last item is a link, not the current page.
    linkLast?: boolean
  }>(),
  {
    variant: 'inline',
    separator: '/',
  }
)

const visibleItems = computed(() =>
  props.items.filter(item => item.title?.trim().length)
)

const breadcrumbItems = computed<BreadcrumbRenderItem[]>(() => {
  const items = visibleItems.value

  return items.map((item, index) => {
    const rawLink = item.link?.trim()
    const isCurrent = index === items.length - 1 && !props.linkLast

    if (!rawLink || isCurrent) {
      return { title: item.title, type: 'current' }
    }

    if (/^https?:\/\//iu.test(rawLink)) {
      return { title: item.title, type: 'external', href: rawLink }
    }

    const normalized =
      rawLink.startsWith('/') || rawLink.startsWith('#')
        ? rawLink
        : `/${rawLink}`
    return { title: item.title, type: 'internal', to: normalized }
  })
})
</script>

<style scoped>
.category-navigation-breadcrumbs {
  display: inline-flex;
  justify-content: center;
  width: 100%;
  font-size: 0.875rem;
  color: rgba(var(--v-theme-text-secondary), 0.9);
}

.category-navigation-breadcrumbs__list {
  display: inline-flex;
  flex-wrap: wrap;
  gap: var(--space-8);
  padding: 0;
  margin: 0;
  list-style: none;
}

.category-navigation-breadcrumbs__item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
}

.category-navigation-breadcrumbs__link {
  display: inline-flex;
  align-items: center;
  color: inherit;
  text-decoration: none;
  transition: color var(--duration-medium) var(--ease-standard);
}

.category-navigation-breadcrumbs__link--interactive {
  cursor: pointer;
}

.category-navigation-breadcrumbs__link--current {
  cursor: default;
  pointer-events: none;
}

.category-navigation-breadcrumbs__link--interactive:hover,
.category-navigation-breadcrumbs__link--interactive:focus-visible {
  color: rgb(var(--v-theme-action-secondary));
  text-decoration: underline;
}

.category-navigation-breadcrumbs__link:focus-visible {
  outline: none;
}

.category-navigation-breadcrumbs__label {
  font-weight: 600;
}

.category-navigation-breadcrumbs__item:last-child
  .category-navigation-breadcrumbs__label {
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.category-navigation-breadcrumbs__divider {
  opacity: 0.6;
  color: inherit;
}

.category-navigation-breadcrumbs--pills {
  width: 100%;
  justify-content: flex-start;
}

.category-navigation-breadcrumbs--pills .category-navigation-breadcrumbs__list {
  gap: var(--space-8);
}

.category-navigation-breadcrumbs--pills
  .category-navigation-breadcrumbs__divider {
  display: none;
}

.category-navigation-breadcrumbs--pills .category-navigation-breadcrumbs__link {
  padding: var(--space-4) var(--space-16);
  border-radius: var(--radius-pill, 999px);
  background: rgba(var(--v-theme-hero-overlay-soft), 0.18);
  font-size: 0.85rem;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: rgba(var(--v-theme-hero-pill-on-dark), 1);
}

.category-navigation-breadcrumbs--pills
  .category-navigation-breadcrumbs__link--interactive:hover,
.category-navigation-breadcrumbs--pills
  .category-navigation-breadcrumbs__link--interactive:focus-visible {
  background: rgba(var(--v-theme-hero-overlay-soft), 0.3);
  color: rgba(var(--v-theme-hero-pill-on-dark), 1);
  text-decoration: none;
}

.category-navigation-breadcrumbs--pills
  .category-navigation-breadcrumbs__link--current {
  background: rgba(var(--v-theme-hero-overlay-soft), 0.14);
}

/* Colour of the banner title, for this variant only: the base rule also serves the page banners (GOU-4955). */
.category-navigation-breadcrumbs--pills
  .category-navigation-breadcrumbs__item:last-child
  .category-navigation-breadcrumbs__label {
  color: rgb(var(--v-theme-text-neutral-strong));
}
</style>
