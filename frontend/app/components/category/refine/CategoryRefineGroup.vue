<template>
  <section class="refine-group" :aria-labelledby="titleId">
    <div class="refine-group__header">
      <h3 :id="titleId" class="refine-group__title">{{ group.title }}</h3>
      <NuxtLink
        v-if="group.helpLink"
        :to="group.helpLink.url"
        class="refine-group__help"
      >
        {{ group.helpLink.label }}
      </NuxtLink>
    </div>

    <ul
      class="refine-group__choices"
      :class="[
        `refine-group__choices--${group.layout}`,
        { 'refine-group__choices--pair': group.choices.length === 2 },
      ]"
      role="list"
    >
      <li v-for="choice in group.choices" :key="choice.key">
        <component
          :is="choice.link ? 'a' : 'button'"
          class="refine-choice"
          :class="[
            `refine-choice--${group.layout}`,
            { 'refine-choice--active': choice.active },
          ]"
          v-bind="stateAttributes(choice)"
          :aria-disabled="isEmpty(choice) || undefined"
          :data-testid="`refine-choice-${choice.key}`"
          @click="onChoiceClick(choice, $event)"
        >
          <span
            v-if="group.layout === 'rows'"
            class="refine-choice__mark"
            aria-hidden="true"
          />
          <span class="refine-choice__label">{{ choice.label }}</span>
          <span v-if="choice.hint" class="refine-choice__hint">
            {{ choice.hint }}
          </span>
          <template v-if="counts[choice.key] !== undefined">
            <span
              v-if="group.layout === 'rows' || !choice.hint"
              class="refine-choice__count"
              aria-hidden="true"
            >
              {{ n(counts[choice.key] ?? 0) }}
            </span>
            <span class="refine-group__sr-only">
              {{ countLabel(counts[choice.key] ?? 0) }}
            </span>
          </template>
        </component>
      </li>
    </ul>

    <a
      v-if="group.parentHref"
      :href="group.parentHref"
      class="refine-group__more"
      :data-testid="`refine-all-${group.id}`"
      @click="onParentClick"
    >
      {{ allLabel }}
    </a>
    <button
      v-else-if="group.other && showOther"
      type="button"
      class="refine-group__more"
      :data-testid="`refine-other-${group.id}`"
      @click="emit('other', group.other.key)"
    >
      {{ group.other.label }}
    </button>
  </section>
</template>

<script setup lang="ts">
import type {
  RefineChoice,
  RefineGroup,
  RefinePage,
  RefineState,
} from '~/utils/_category-refine'

const props = defineProps<{
  group: RefineGroup
  /** Number of products by choice key; a missing one is not shown. */
  counts: Record<string, number>
  /** Whether the filter for the other values has something to offer. */
  showOther: boolean
}>()

const emit = defineEmits<{
  /** A page to open; the event tells a plain click from one that opens a tab. */
  open: [RefinePage, MouseEvent]
  toggle: [RefineState]
  other: [key: string]
}>()

const { t, te, n } = useI18n()
const { translatePlural } = usePluralizedTranslation()
const titleId = useId()

const allLabel = computed(() => {
  const key = `category.refine.all.${props.group.id}`
  return te(key) ? t(key) : t('category.refine.all.default')
})

const countLabel = (count: number) =>
  translatePlural('category.refine.productsCount', count, { count: n(count) })

// It stays focusable and announced: a native `disabled` would drop the focus when a number falls to 0.
const isEmpty = (choice: RefineChoice) =>
  !choice.active && props.counts[choice.key] === 0

const stateAttributes = ({ link, active }: RefineChoice) =>
  link
    ? {
        href: link.href,
        'aria-current': link.current ? 'page' : active ? 'true' : undefined,
      }
    : { type: 'button', 'aria-pressed': active }

const onChoiceClick = (choice: RefineChoice, event: MouseEvent) => {
  if (isEmpty(choice)) {
    event.preventDefault()
  } else if (choice.link) {
    emit('open', { ...choice.link, state: choice.state }, event)
  } else {
    emit('toggle', choice.active ? props.group.clearedState : choice.state)
  }
}

const onParentClick = (event: MouseEvent) => {
  if (props.group.parentHref) {
    emit(
      'open',
      {
        href: props.group.parentHref,
        subCategoryId: null,
        current: false,
        state: props.group.clearedState,
      },
      event
    )
  }
}
</script>

<style scoped lang="sass">
.refine-group
  // The mobile drawer sets `--refine-target-size` (44 px touch targets).
  --refine-line-height: var(--refine-target-size, 2rem)
  display: flex
  flex-direction: column
  gap: var(--space-8)

  &__header
    display: flex
    flex-wrap: wrap
    align-items: baseline
    justify-content: space-between
    column-gap: var(--space-8)

  &__title
    margin: 0
    font-size: 0.9375rem
    font-weight: 700
    line-height: 1.35
    color: rgb(var(--v-theme-text-primary))

  &__help
    display: inline-flex
    align-items: center
    min-height: var(--refine-target-size, 0)
    font-size: 0.8125rem

  &__help,
  &__more
    color: rgb(var(--v-theme-text-link))
    text-decoration: underline
    text-underline-offset: 2px
    border-radius: var(--radius-control)

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-focus-ring))
      outline-offset: 2px

  &__more
    align-self: flex-start
    padding: 0
    border: 0
    background: none
    font-size: 0.875rem
    line-height: var(--refine-line-height)
    text-align: start
    cursor: pointer

  &__choices
    margin: 0
    padding: 0
    list-style: none

    > li
      display: flex
      min-width: 0

    &--tiles
      display: grid
      grid-template-columns: repeat(3, minmax(0, 1fr))
      gap: var(--space-8)

    &--pair
      grid-template-columns: repeat(2, minmax(0, 1fr))

    &--rows
      display: flex
      flex-direction: column

  &__sr-only
    position: absolute
    width: 1px
    height: 1px
    margin: -1px
    padding: 0
    overflow: hidden
    clip: rect(0, 0, 0, 0)
    white-space: nowrap
    border: 0

.refine-choice
  position: relative
  flex: 1 1 auto
  min-width: 0
  border-radius: var(--radius-control)
  background: none
  color: rgb(var(--v-theme-text-primary))
  text-decoration: none
  cursor: pointer
  transition: background-color var(--duration-short) var(--ease-standard), border-color var(--duration-short) var(--ease-standard)

  &:focus-visible
    outline: 2px solid rgb(var(--v-theme-focus-ring))
    outline-offset: 2px

  // On a touch screen the hover style would stay after the tap, like a choice made.
  @media (hover: hover)
    &:hover:not([aria-disabled='true'], .refine-choice--active)
      background: rgb(var(--v-theme-surface-band))

  &__hint,
  &__count
    color: rgb(var(--v-theme-text-secondary))
    font-variant-numeric: tabular-nums

  &[aria-disabled='true']
    cursor: not-allowed

    .refine-choice__label
      color: rgb(var(--v-theme-text-secondary))
      font-weight: 400
      text-decoration: line-through

  // The second line keeps its place while the number is loading.
  &--tiles
    display: grid
    grid-template-rows: 1fr 1rem
    align-items: center
    justify-items: center
    min-height: 3.25rem
    padding: var(--space-4)
    border: 1px solid rgb(var(--v-theme-border-control))
    font-size: 0.875rem
    line-height: 1.2
    text-align: center

    .refine-choice__label
      font-weight: 700

    .refine-choice__hint,
    .refine-choice__count
      font-size: 0.75rem

    &.refine-choice--active
      border-color: rgb(var(--v-theme-text-primary))
      background: rgb(var(--v-theme-text-primary))
      color: rgb(var(--v-theme-surface-card))

      .refine-choice__hint,
      .refine-choice__count
        color: inherit

  &--rows
    display: flex
    align-items: center
    gap: var(--space-8)
    min-height: var(--refine-line-height)
    padding: var(--space-4)
    margin-inline: calc(-1 * var(--space-4))
    border: 0
    font-size: 0.9375rem
    line-height: 1.25
    text-align: start

    .refine-choice__hint,
    .refine-choice__count
      font-size: 0.8125rem

    .refine-choice__count
      margin-inline-start: auto

    &.refine-choice--active
      background: rgb(var(--v-theme-surface-band))

      .refine-choice__label
        font-weight: 700

  &__mark
    flex: 0 0 auto
    width: 1.125rem
    height: 1.125rem
    border: 2px solid rgb(var(--v-theme-border-control))
    border-radius: 50%

    .refine-choice--active &
      border-width: 5px
      border-color: rgb(var(--v-theme-action-secondary))

// The dark theme paints no light surface: the choice made takes the fill of the actions.
.v-theme--dark-v1 .refine-choice--tiles.refine-choice--active
  border-color: rgb(var(--v-theme-action-bg))
  background: rgb(var(--v-theme-action-bg))
  color: rgb(var(--v-theme-text-on-action))

@media (prefers-reduced-motion: reduce)
  .refine-choice
    transition: none
</style>
