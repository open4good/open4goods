<script setup lang="ts">
// Buying guides of the "Vitrine" home page (GOU-5947): one coloured block per category that has guides, with its
// product on top. Every published guide is a link of the server HTML, without a cap (GOU-4454, GOU-4729).
import { computed, type DeepReadonly } from 'vue'
import { useVerticalsLinks } from '~/composables/categories/useVerticalsLinks'
import { humanizeSlug } from '~/utils/_product-title'
import { layoutGuideWall } from '~/utils/home-guide-wall'
import {
  hasHomeVitrineVisual,
  homeVitrineObject,
} from '~/utils/home-vitrine-visuals'
import type { VerticalConfigDto } from '~~/shared/api-client'

const props = defineProps<{
  /** For the image of a category without cut-out product. */
  verticals: readonly DeepReadonly<VerticalConfigDto>[]
}>()

const { t, locale } = useI18n()
const links = await useVerticalsLinks()

// Largest box of a product, in the styles below.
const OBJECT_BOX = { width: 270, height: 180 }

const resolveObject = (id: string) => {
  if (!hasHomeVitrineVisual(id)) {
    return undefined
  }
  const image = homeVitrineObject(id)
  const ratio = image.width / image.height
  return {
    ...image,
    sizes: `${Math.round(Math.min(OBJECT_BOX.width, OBJECT_BOX.height * ratio))}px`,
    style: { '--object-ratio': ratio.toFixed(3) },
  }
}

const blocks = computed(() => {
  const withGuides = links.value.filter(({ guides }) => guides.length)
  const layout = layoutGuideWall(withGuides.map(({ guides }) => guides.length))
  return withGuides.map(({ id, title, href, icon, guides }, index) => {
    const { span, mediumSpan, tone } = layout[index]!
    return {
      id,
      title,
      href,
      object: resolveObject(id),
      image: props.verticals.find(vertical => vertical.id === id)?.imageSmall,
      icon: icon || 'mdi-shape-outline',
      isLarge: span === 7,
      tone,
      style: { '--span': span, '--medium-span': mediumSpan },
      guides: guides.map(guide => ({
        href: guide.href,
        label:
          guide.title || humanizeSlug(guide.slug, locale.value) || guide.slug,
      })),
    }
  })
})
</script>

<template>
  <section
    v-if="blocks.length"
    class="vitrine-guides"
    aria-labelledby="home-guides-title"
    data-testid="home-guides"
  >
    <div class="vitrine-guides__backdrop" aria-hidden="true" />
    <div class="vitrine-guides__inner">
      <h2 id="home-guides-title" class="vitrine-guides__title">
        {{ t('home.crawlLinks.title') }}
      </h2>

      <div class="vitrine-guides__wall">
        <div
          v-for="block in blocks"
          :key="block.id"
          class="vitrine-guides__block"
          :class="{ 'vitrine-guides__block--large': block.isLarge }"
          :style="block.style"
        >
          <div
            class="vitrine-guides__panel"
            :class="`vitrine-guides__panel--tone-${block.tone}`"
          >
            <h3 class="vitrine-guides__category">
              <NuxtLink :to="block.href">{{ block.title }}</NuxtLink>
            </h3>
            <ul class="vitrine-guides__list">
              <li v-for="guide in block.guides" :key="guide.href">
                <NuxtLink :to="guide.href">{{ guide.label }}</NuxtLink>
              </li>
            </ul>
          </div>
          <img
            v-if="block.object"
            class="vitrine-guides__object"
            v-bind="block.object"
            alt=""
            loading="lazy"
            decoding="async"
            data-parallax="-0.04"
          />
          <span
            v-else
            class="vitrine-guides__object vitrine-guides__object--tile"
            aria-hidden="true"
            data-parallax="-0.04"
          >
            <img
              v-if="block.image"
              :src="block.image"
              alt=""
              width="72"
              height="72"
              loading="lazy"
              decoding="async"
            />
            <v-icon v-else :icon="block.icon" size="48" />
          </span>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped lang="sass">
// Exception of the home page to the charter (docs/design/echelles.md): slanted shapes, vivid fills, title sizes.
.vitrine-guides
  // Mobile values, then those from 960 px.
  --object-width: 112px
  --object-height: 96px
  // Part of a product inside its block: with its movement, it stays above the links, and beside the name.
  --object-sink: 40px
  --slant: 12px
  // Slanted edges of the ground, in pixels and under the top padding: a share of the height crossed the title of a long
  // section (GOU-5949).
  --ground-slant: 50px
  position: relative
  isolation: isolate
  padding: 70px var(--home-vitrine-gutter, 20px) 90px

  &__backdrop
    position: absolute
    inset: 0
    z-index: -1
    background: rgb(var(--v-theme-surface-card))
    clip-path: polygon(0 var(--ground-slant), 100% 0, 100% calc(100% - var(--ground-slant)), 0 100%)

  // Without the blog in between (Austria), it runs under the slant of the questions: 106 px at most (GOU-5949).
  &:has(+ .vitrine-questions) &__backdrop
    bottom: -106px
    clip-path: polygon(0 var(--ground-slant), 100% 0, 100% 100%, 0 100%)

  &__inner
    max-width: var(--home-vitrine-width, 1240px)
    margin-inline: auto

  &__title
    margin: 0
    font-size: clamp(32px, 4.4vw, 60px)
    font-weight: 700
    line-height: 1.05
    letter-spacing: -0.02em
    text-wrap: balance

  &__wall
    display: grid
    row-gap: 76px
    margin-top: 80px

  &__block
    position: relative
    display: grid
    // Never the width of a long name: the page would cut the block.
    grid-template-columns: minmax(0, 1fr)
    container-type: inline-size

  // The fill is that of the texts' own box, so that their contrast is the one they show. Its slanted edges run over
  // the grid cell by `--slant` on the right: upwards, or downwards on even blocks.
  &__panel
    margin-top: calc(-1 * var(--slant))
    padding: calc(28px + var(--slant)) 20px 32px
    color: rgb(var(--v-theme-text-on-gradient))
    clip-path: polygon(0 var(--slant), 100% 0, 100% calc(100% - var(--slant)), 0 100%)

    // Each fill with the text role made for it. Two blocks that touch never share theirs (`layoutGuideWall`).
    &--tone-0
      background: rgb(var(--v-theme-gradient-start))

    &--tone-1,
    &--tone-4
      background: rgb(var(--v-theme-brand-ink))
      color: rgb(var(--v-theme-text-on-inverse))

    &--tone-2
      background: rgb(var(--v-theme-gradient-end))

    &--tone-3
      background: rgba(var(--v-theme-gradient-start), 0.25)
      color: rgb(var(--v-theme-text-primary))

    &--tone-4
      background: rgb(var(--v-theme-surface-inverse))

  &__block:nth-child(even) &__panel
    margin-block: 0 calc(-1 * var(--slant))
    padding-block: 28px calc(32px + var(--slant))
    clip-path: polygon(0 0, 100% var(--slant), 100% 100%, 0 calc(100% - var(--slant)))

  // In dark, `brand-ink` is too close to the end of the gradient to tell two neighbours apart.
  .v-theme--dark-v1 &__panel--tone-1
    background: rgba(var(--v-theme-gradient-end), 0.4)
    color: rgb(var(--v-theme-text-primary))

  &__category
    margin: 0 0 var(--space-12)
    padding-right: calc(var(--object-width) - 4px)
    font-size: clamp(24px, 6.2vw, 26px)
    font-weight: 700
    line-height: 1.05
    letter-spacing: -0.02em
    overflow-wrap: break-word

  &__list
    margin: 0
    padding: 0
    list-style: none
    // A long list takes two columns where the block has room for them.
    columns: 2 260px
    gap: var(--space-32)

    &:not(:has(li:nth-child(7)))
      columns: auto

    li
      break-inside: avoid

    a
      display: block
      padding-block: 9px
      font-weight: 600
      line-height: 1.3
      text-decoration-thickness: 1px
      text-wrap: pretty

  a
    color: inherit
    text-underline-offset: 4px

    &:focus-visible
      outline: 2px solid currentColor
      outline-offset: -2px

  &__object
    position: absolute
    right: 8px
    bottom: calc(100% - var(--object-sink))
    width: min(var(--object-width), var(--object-height) * var(--object-ratio))
    height: auto
    filter: drop-shadow(0 18px 14px rgba(var(--v-theme-shadow-primary-600), 0.32))
    pointer-events: none

  &__object--tile
    display: grid
    place-items: center
    width: 96px
    height: 96px
    border-radius: var(--radius-card, 16px)
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-accent))

// The longest names ("Weinkühlschränke") do not fit beside the product: it moves up, off their line.
@media (max-width: 389.98px)
  .vitrine-guides
    --object-height: 84px
    --object-sink: 22px

    &__category
      padding-right: 0

    // Its shadow would fall on the name.
    &__object
      filter: none

@media (min-width: 960px)
  .vitrine-guides
    --object-width: 168px
    --object-height: 136px
    --object-sink: 16px
    --slant: 18px
    --ground-slant: 72px
    padding-block: 130px 150px

    &__wall
      grid-template-columns: repeat(12, minmax(0, 1fr))
      gap: 120px 22px
      margin-top: 158px

    &__block
      grid-column: span var(--medium-span)

    &__block--large
      --object-width: min(270px, 40cqi)
      --object-height: 180px
      --object-sink: 60px

    &__panel
      padding: calc(40px + var(--slant)) 28px 40px

    &__block:nth-child(even) &__panel
      padding-block: 40px calc(40px + var(--slant))

    &__category
      padding-right: 0
      // 30 px, less in the narrowest blocks: "Weinkühlschränke" keeps one line.
      font-size: clamp(26px, 9.6cqi, 30px)

    &__block--large &__category
      padding-right: var(--object-width)

    &__list
      font-size: 17px

    &__object
      right: 22px

@media (min-width: 1240px)
  .vitrine-guides__block
    grid-column: span var(--span)
</style>
