<template>
  <section
    class="page-banner"
    :class="[`page-banner--${tone}`, { 'page-banner--detached': detached }]"
    :aria-labelledby="headingId"
    data-testid="page-banner"
  >
    <div
      class="page-banner__inner"
      :class="{ 'page-banner__inner--aside': hasAside }"
    >
      <div class="page-banner__copy">
        <CategoryNavigationBreadcrumbs
          v-if="breadcrumbs.length"
          v-bind="{
            items: breadcrumbs,
            ariaLabel: breadcrumbAriaLabel,
            linkLast: breadcrumbLinkLast,
          }"
          separator="›"
          class="page-banner__breadcrumbs text-body-medium"
        />
        <component
          :is="headingLevel"
          :id="headingId"
          class="page-banner__title text-headline-large"
        >
          {{ title }}
        </component>
        <p
          v-if="meta && metaLink"
          class="page-banner__meta text-body-medium"
          :aria-live="metaLive ? 'polite' : undefined"
        >
          <NuxtLink :to="metaLink.to" class="page-banner__meta-link">{{
            metaLink.label
          }}</NuxtLink>
          · {{ meta }}
        </p>
        <p
          v-else-if="meta"
          class="page-banner__meta text-body-medium"
          :aria-live="metaLive ? 'polite' : undefined"
        >
          {{ meta }}
        </p>
        <div v-if="$slots.intro" class="page-banner__intro text-body-large">
          <slot name="intro" />
        </div>
        <nav
          v-if="chips.length"
          class="page-banner__chips"
          :aria-label="chipsAriaLabel"
        >
          <NuxtLink
            v-for="chip in chips"
            :key="chip.to"
            :to="chip.to"
            class="page-banner__chip text-body-medium"
            :class="{ 'page-banner__chip--current': chip.current }"
            :aria-current="chip.current ? 'page' : undefined"
          >
            {{ chip.label }}
          </NuxtLink>
        </nav>
        <div v-if="$slots.action" class="page-banner__action">
          <slot name="action" />
        </div>
      </div>

      <aside v-if="hasAside" class="page-banner__aside">
        <slot name="aside" />
      </aside>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, useSlots } from 'vue'

import CategoryNavigationBreadcrumbs from '~/components/category/navigation/CategoryNavigationBreadcrumbs.vue'

// Common page banner of the DA v1 (docs/design/bandeau-en-tete.md): breadcrumb, h1 on the left, one meta
// line, an intro of 2 lines at most and one action. `plain` is the white banner with a rule (choice 9 A);
// `gradient` the category banner on the brand gradient (docs/design/couleurs.md § 4.2), chosen by the page.
export type PageBannerChip = { label: string; to: string; current?: boolean }

withDefaults(
  defineProps<{
    title: string
    headingId: string
    // `headingLevel` of PageHeader: h2 when the page has its own h1 above (`/questions`, GOU-4203).
    headingLevel?: 'h1' | 'h2' | 'h3' | 'h4' | 'h5' | 'h6'
    tone?: 'plain' | 'gradient'
    // The banner is not flush with the app bar (in a container, or under other content): it stays in its box
    // instead of running under the rounded corners of the bar.
    detached?: boolean
    breadcrumbs?: Array<{ title: string; link?: string }>
    breadcrumbAriaLabel?: string
    // The trail ends at the parent page, kept as a link (guides).
    breadcrumbLinkLast?: boolean
    meta?: string | null
    // The meta counts what a filter of the page keeps (`/categories` v2, GOU-4715): announced when it changes.
    metaLive?: boolean
    // Link before the meta, in the same line: the category of the comparator (GOU-4977). None by default.
    metaLink?: { label: string; to: string } | null
    chips?: PageBannerChip[]
    chipsAriaLabel?: string
  }>(),
  {
    headingLevel: 'h1',
    tone: 'plain',
    detached: false,
    breadcrumbs: () => [],
    breadcrumbAriaLabel: '',
    meta: null,
    metaLive: false,
    metaLink: null,
    chips: () => [],
    chipsAriaLabel: '',
  }
)

const slots = useSlots()
const hasAside = computed(() => Boolean(slots.aside))
</script>

<style scoped lang="sass">
.page-banner
  display: block
  padding: var(--space-16)
  background: rgb(var(--v-theme-surface-card))
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle))
  color: rgb(var(--v-theme-text-secondary))

  // Background and rule span the window; the content sits in the page column (`page-column`, 1 200 px, 16 px
  // gutter), its edge on the content edge of that column: 136 px at 1440 px. Under 1 216 px the banner padding
  // (16, then 24 px) still sets the edge, as before. The category page shares the column (GOU-4020). A full-width
  // page (search, categories) sets the column to the window: the edge is the banner padding.
  &__inner
    display: grid
    grid-template-columns: minmax(0, 1fr)
    gap: var(--space-16)
    max-width: calc(var(--layout-content-max-width) - 2 * var(--space-16))
    margin-inline: auto

  &__copy
    min-width: 0

  // The breadcrumb root carries both classes: doubled to outrank its own scoped style. Its links are 24 px high
  // (WCAG 2.5.8, GOU-4713): the 4 px come out of the gap under it, so the title does not move.
  &__breadcrumbs.category-navigation-breadcrumbs
    justify-content: flex-start
    margin-bottom: var(--space-4)
    color: inherit

  &__breadcrumbs

    :deep(.category-navigation-breadcrumbs__link)
      min-height: 24px
      color: inherit
      text-decoration: underline
      text-underline-offset: 2px

    :deep(.category-navigation-breadcrumbs__link--current),
    :deep(.category-navigation-breadcrumbs__item:last-child .category-navigation-breadcrumbs__label)
      color: rgb(var(--v-theme-text-primary))
      text-decoration: none

    :deep(.category-navigation-breadcrumbs__divider)
      opacity: 1

  &__title
    margin: 0
    color: rgb(var(--v-theme-text-primary))

  &__meta
    margin: var(--space-4) 0 0
    overflow: hidden
    white-space: nowrap
    text-overflow: ellipsis

  &__intro
    margin-top: var(--space-12)
    max-width: 72ch

    :deep(p)
      display: -webkit-box
      margin: 0
      overflow: hidden
      -webkit-line-clamp: 2
      -webkit-box-orient: vertical

    :deep(strong)
      color: rgb(var(--v-theme-text-primary))

  // The vertical padding makes the target 24 px high at least, without a taller line.
  &__meta-link
    padding-block: var(--space-4)
    color: rgb(var(--v-theme-text-link))
    text-underline-offset: 2px

  &__chips
    display: flex
    flex-wrap: nowrap
    gap: var(--space-8)
    margin-top: var(--space-12)
    // Room for the 2 px focus ring offset by 2 px, cut otherwise by the scroll container; the negative margin
    // puts the first chip on the content edge, as the h1 (GOU-4010).
    margin-inline: calc(-1 * var(--space-4))
    padding: var(--space-4)
    overflow-x: auto
    scrollbar-width: none

  // One action besides the chips: search field, link to the article products, back link.
  &__action
    margin-top: var(--space-12)
    max-width: 720px

    // The banner sets the gaps around the action, not the margins the page gave it.
    > :deep(:first-child)
      margin-top: 0

    > :deep(:last-child)
      margin-bottom: 0

    // Vuetify fades the field label to 4.29:1 on surface.card: full opacity in text.secondary (AA).
    :deep(.v-field-label)
      color: rgb(var(--v-theme-text-secondary))
      opacity: 1

    // Same for the placeholder of a search (0.38 light, 0.5 dark: under AA, GOU-4147), `/categories` and the 404,
    // once the label floats: before, Vuetify hides the placeholder under the label.
    :deep([role='search'] .v-field--active input::placeholder)
      color: rgb(var(--v-theme-text-secondary))
      opacity: 1

  &__chip
    flex: none
    display: inline-flex
    align-items: center
    min-height: 32px
    padding: var(--space-4) var(--space-12)
    border: 1px solid rgb(var(--v-theme-border-control))
    border-radius: var(--radius-pill, 999px)
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-primary))
    text-decoration: none

  &__chip--current
    background: rgb(var(--v-theme-text-primary))
    border-color: rgb(var(--v-theme-text-primary))
    color: rgb(var(--v-theme-surface-card))

  &__aside
    align-self: center
    padding: var(--space-16)
    border: 1px solid rgb(var(--v-theme-border-subtle))
    border-radius: var(--radius-control, 8px)
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-secondary))

  :deep(a:focus-visible),
  :deep(.category-navigation-breadcrumbs__link:focus-visible),
  &__chip:focus-visible
    outline: 2px solid rgb(var(--v-theme-focus-ring))
    outline-offset: 2px

// The banner runs under the rounded corners of the app bar (`--app-bar-radius`), which otherwise show the grey
// page background at scroll 0. A shadow only: the box keeps its height.
.page-banner--plain:not(.page-banner--detached)
  box-shadow: 0 calc(-1 * var(--app-bar-radius)) 0 rgb(var(--v-theme-surface-card))

// Category banner on the gradient: two stops, #0088D6 retired. Every text takes `text.on-gradient`; chips and
// the sub-category card keep an opaque `surface.card` with a 1 px `text.on-gradient` outline (required).
.page-banner--gradient
  // Under the corners of the app bar, a shadow cannot carry the gradient: it is painted under a transparent top
  // border, whose height the margin takes back.
  background: linear-gradient(120deg, rgb(var(--v-theme-gradient-start)), rgb(var(--v-theme-gradient-end))) border-box
  border-top: var(--app-bar-radius) solid transparent
  border-bottom: 0
  margin-top: calc(-1 * var(--app-bar-radius))
  color: rgb(var(--v-theme-text-on-gradient))

  .page-banner__title,
  .page-banner__intro :deep(strong),
  .page-banner__breadcrumbs :deep(.category-navigation-breadcrumbs__link--current),
  .page-banner__breadcrumbs :deep(.category-navigation-breadcrumbs__item:last-child .category-navigation-breadcrumbs__label)
    color: inherit

  .page-banner__breadcrumbs :deep(.category-navigation-breadcrumbs__link--interactive:hover)
    color: inherit

  .page-banner__chip,
  .page-banner__aside
    border-color: rgb(var(--v-theme-text-on-gradient))

  .page-banner__chip--current
    background: rgb(var(--v-theme-text-on-gradient))
    color: rgb(var(--v-theme-surface-card))

  :deep(a:focus-visible),
  :deep(.category-navigation-breadcrumbs__link:focus-visible),
  .page-banner__chip:focus-visible
    outline-color: rgb(var(--v-theme-text-on-gradient))

@media (min-width: 960px)
  .page-banner
    padding: var(--space-24)

  .page-banner__inner--aside
    grid-template-columns: minmax(0, 1fr) minmax(220px, 300px)
    gap: var(--space-32)

  .page-banner__chips
    flex-wrap: wrap
</style>
