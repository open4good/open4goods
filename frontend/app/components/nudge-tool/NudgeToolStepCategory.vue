<template>
  <div
    class="nudge-step-category"
    :class="{ 'nudge-step-category--compact': compact }"
  >
    <!-- Header removed, moved to Wizard -->

    <v-slide-group
      v-if="!mobile"
      v-model="selected"
      class="nudge-step-category__slider"
      show-arrows
      center-active
      mandatory
    >
      <template #prev="prevArrowProps">
        <v-btn
          v-bind="prevArrowProps"
          class="nudge-step-category__arrow nudge-step-category__arrow--prev"
          icon="mdi-chevron-left"
          variant="flat"
          size="small"
          :aria-label="$t('nudge-tool.actions.previous')"
        />
      </template>

      <template #next="nextArrowProps">
        <v-btn
          v-bind="nextArrowProps"
          class="nudge-step-category__arrow nudge-step-category__arrow--next"
          icon="mdi-chevron-right"
          variant="flat"
          size="small"
          :aria-label="$t('nudge-tool.actions.next')"
        />
      </template>

      <v-slide-group-item
        v-for="category in categories"
        :key="category.id"
        :value="category.id ?? ''"
        :disabled="isCategoryDisabled(category)"
      >
        <template #default="{ isSelected, toggle }">
          <v-tooltip
            v-if="category.tooltip"
            location="top"
            :text="category.tooltip"
          >
            <template #activator="{ props: tooltipProps }">
              <ClientOnly v-if="isStaticCategory(category)">
                <div
                  class="nudge-step-category__card-link"
                  v-bind="tooltipProps"
                >
                  <v-card
                    class="nudge-step-category__card nudge-option-card"
                    :class="{
                      'nudge-option-card--selected':
                        !isExternalCategory(category) && isSelected,
                      'nudge-option-card--disabled':
                        isCategoryDisabled(category),
                      'nudge-step-category__card--static':
                        isStaticCategory(category),
                    }"
                    variant="flat"
                    rounded="xl"
                    :href="category.externalLink || undefined"
                    :target="category.externalLink ? '_blank' : undefined"
                    :rel="
                      category.externalLink
                        ? 'noopener noreferrer nofollow'
                        : undefined
                    "
                    :role="category.externalLink ? 'link' : 'button'"
                    :aria-pressed="
                      (!isExternalCategory(category) && isSelected).toString()
                    "
                    :ripple="!isCategoryDisabled(category)"
                    :aria-disabled="
                      isCategoryDisabled(category) ? 'true' : undefined
                    "
                    :tabindex="isCategoryDisabled(category) ? -1 : 0"
                    @click="() => handleSelect(category, toggle)"
                    v-on="keyboardListeners(category, toggle)"
                  >
                    <div class="nudge-step-category__image">
                      <v-img
                        :src="category.imageMedium || category.imageSmall"
                        :alt="category.verticalHomeTitle ?? category.id ?? ''"
                        aspect-ratio="1"
                        class="nudge-step-category__img"
                        cover
                      >
                        <template #placeholder>
                          <div class="nudge-step-category__fallback">
                            <v-icon
                              :icon="category.mdiIcon ?? 'mdi-tag'"
                              size="28"
                            />
                          </div>
                        </template>

                        <template #error>
                          <div class="nudge-step-category__fallback">
                            <v-icon
                              :icon="category.mdiIcon ?? 'mdi-tag'"
                              size="28"
                            />
                          </div>
                        </template>
                      </v-img>
                    </div>
                    <p class="nudge-step-category__name">
                      {{ category.verticalHomeTitle ?? category.id }}
                    </p>
                  </v-card>
                </div>
              </ClientOnly>
              <div
                v-else
                class="nudge-step-category__card-link"
                v-bind="tooltipProps"
              >
                <v-card
                  class="nudge-step-category__card nudge-option-card"
                  :class="{
                    'nudge-option-card--selected':
                      !isExternalCategory(category) && isSelected,
                    'nudge-option-card--disabled': isCategoryDisabled(category),
                    'nudge-step-category__card--static':
                      isStaticCategory(category),
                  }"
                  variant="flat"
                  rounded="xl"
                  :href="category.externalLink || undefined"
                  :target="category.externalLink ? '_blank' : undefined"
                  :rel="
                    category.externalLink
                      ? 'noopener noreferrer nofollow'
                      : undefined
                  "
                  :role="category.externalLink ? 'link' : 'button'"
                  :aria-pressed="
                    (!isExternalCategory(category) && isSelected).toString()
                  "
                  :ripple="!isCategoryDisabled(category)"
                  :aria-disabled="
                    isCategoryDisabled(category) ? 'true' : undefined
                  "
                  :tabindex="isCategoryDisabled(category) ? -1 : 0"
                  @click="() => handleSelect(category, toggle)"
                  v-on="keyboardListeners(category, toggle)"
                >
                  <div class="nudge-step-category__image">
                    <v-img
                      :src="category.imageMedium || category.imageSmall"
                      :alt="category.verticalHomeTitle ?? category.id ?? ''"
                      aspect-ratio="1"
                      class="nudge-step-category__img"
                      cover
                    >
                      <template #placeholder>
                        <div class="nudge-step-category__fallback">
                          <v-icon
                            :icon="category.mdiIcon ?? 'mdi-tag'"
                            size="28"
                          />
                        </div>
                      </template>

                      <template #error>
                        <div class="nudge-step-category__fallback">
                          <v-icon
                            :icon="category.mdiIcon ?? 'mdi-tag'"
                            size="28"
                          />
                        </div>
                      </template>
                    </v-img>
                  </div>
                  <p class="nudge-step-category__name">
                    {{ category.verticalHomeTitle ?? category.id }}
                  </p>
                </v-card>
              </div>
            </template>
          </v-tooltip>
          <ClientOnly v-else-if="isStaticCategory(category)">
            <div class="nudge-step-category__card-link">
              <v-card
                class="nudge-step-category__card nudge-option-card"
                :class="{
                  'nudge-option-card--selected':
                    !isExternalCategory(category) && isSelected,
                  'nudge-option-card--disabled': isCategoryDisabled(category),
                  'nudge-step-category__card--static':
                    isStaticCategory(category),
                }"
                variant="flat"
                rounded="xl"
                :href="category.externalLink || undefined"
                :target="category.externalLink ? '_blank' : undefined"
                :rel="
                  category.externalLink
                    ? 'noopener noreferrer nofollow'
                    : undefined
                "
                :role="category.externalLink ? 'link' : 'button'"
                :aria-pressed="
                  (!isExternalCategory(category) && isSelected).toString()
                "
                :ripple="!isCategoryDisabled(category)"
                :aria-disabled="
                  isCategoryDisabled(category) ? 'true' : undefined
                "
                :tabindex="isCategoryDisabled(category) ? -1 : 0"
                @click="() => handleSelect(category, toggle)"
                v-on="keyboardListeners(category, toggle)"
              >
                <div class="nudge-step-category__image">
                  <v-img
                    :src="category.imageMedium || category.imageSmall"
                    :alt="category.verticalHomeTitle ?? category.id ?? ''"
                    aspect-ratio="1"
                    class="nudge-step-category__img"
                    cover
                  >
                    <template #placeholder>
                      <div class="nudge-step-category__fallback">
                        <v-icon
                          :icon="category.mdiIcon ?? 'mdi-tag'"
                          size="28"
                        />
                      </div>
                    </template>

                    <template #error>
                      <div class="nudge-step-category__fallback">
                        <v-icon
                          :icon="category.mdiIcon ?? 'mdi-tag'"
                          size="28"
                        />
                      </div>
                    </template>
                  </v-img>
                </div>
                <p class="nudge-step-category__name">
                  {{ category.verticalHomeTitle ?? category.id }}
                </p>
              </v-card>
            </div>
          </ClientOnly>
          <div v-else class="nudge-step-category__card-link">
            <v-card
              class="nudge-step-category__card nudge-option-card"
              :class="{
                'nudge-option-card--selected':
                  !isExternalCategory(category) && isSelected,
                'nudge-option-card--disabled': isCategoryDisabled(category),
                'nudge-step-category__card--static': isStaticCategory(category),
              }"
              variant="flat"
              rounded="xl"
              :href="category.externalLink || undefined"
              :target="category.externalLink ? '_blank' : undefined"
              :rel="
                category.externalLink
                  ? 'noopener noreferrer nofollow'
                  : undefined
              "
              :role="category.externalLink ? 'link' : 'button'"
              :aria-pressed="
                (!isExternalCategory(category) && isSelected).toString()
              "
              :ripple="!isCategoryDisabled(category)"
              :aria-disabled="isCategoryDisabled(category) ? 'true' : undefined"
              :tabindex="isCategoryDisabled(category) ? -1 : 0"
              @click="() => handleSelect(category, toggle)"
              v-on="keyboardListeners(category, toggle)"
            >
              <div class="nudge-step-category__image">
                <v-img
                  :src="category.imageMedium || category.imageSmall"
                  :alt="category.verticalHomeTitle ?? category.id ?? ''"
                  aspect-ratio="1"
                  class="nudge-step-category__img"
                  cover
                >
                  <template #placeholder>
                    <div class="nudge-step-category__fallback">
                      <v-icon :icon="category.mdiIcon ?? 'mdi-tag'" size="28" />
                    </div>
                  </template>

                  <template #error>
                    <div class="nudge-step-category__fallback">
                      <v-icon :icon="category.mdiIcon ?? 'mdi-tag'" size="28" />
                    </div>
                  </template>
                </v-img>
              </div>
              <p class="nudge-step-category__name">
                {{ category.verticalHomeTitle ?? category.id }}
              </p>
            </v-card>
          </div>
        </template>
      </v-slide-group-item>
    </v-slide-group>

    <div
      v-else
      class="nudge-step-category__list nudge-step-category__list--mobile"
    >
      <template v-for="category in categories" :key="category.id">
        <ClientOnly v-if="isStaticCategory(category)">
          <div class="nudge-step-category__card-link-mobile">
            <v-card
              class="nudge-step-category__card-mobile nudge-option-card"
              :class="{
                'nudge-option-card--selected':
                  !isExternalCategory(category) && selected === category.id,
                'nudge-option-card--disabled': isCategoryDisabled(category),
                'nudge-step-category__card-mobile--static':
                  isStaticCategory(category),
              }"
              variant="flat"
              rounded="xl"
              :href="category.externalLink || undefined"
              :target="category.externalLink ? '_blank' : undefined"
              :rel="
                category.externalLink
                  ? 'noopener noreferrer nofollow'
                  : undefined
              "
              :role="category.externalLink ? 'link' : 'button'"
              :aria-pressed="
                (
                  !isExternalCategory(category) && selected === category.id
                ).toString()
              "
              :ripple="!isCategoryDisabled(category)"
              :aria-disabled="isCategoryDisabled(category) ? 'true' : undefined"
              :tabindex="isCategoryDisabled(category) ? -1 : 0"
              @click="() => handleSelect(category)"
              v-on="keyboardListeners(category)"
            >
              <div class="nudge-step-category__image-mobile">
                <v-img
                  :src="category.imageMedium || category.imageSmall"
                  :alt="category.verticalHomeTitle ?? category.id ?? ''"
                  aspect-ratio="1"
                  class="nudge-step-category__img"
                  cover
                >
                  <template #placeholder>
                    <div class="nudge-step-category__fallback">
                      <v-icon :icon="category.mdiIcon ?? 'mdi-tag'" size="28" />
                    </div>
                  </template>

                  <template #error>
                    <div class="nudge-step-category__fallback">
                      <v-icon :icon="category.mdiIcon ?? 'mdi-tag'" size="28" />
                    </div>
                  </template>
                </v-img>
              </div>
              <p class="nudge-step-category__name-mobile">
                {{ category.verticalHomeTitle ?? category.id }}
              </p>
            </v-card>
          </div>
        </ClientOnly>

        <div v-else class="nudge-step-category__card-link-mobile">
          <v-card
            class="nudge-step-category__card-mobile nudge-option-card"
            :class="{
              'nudge-option-card--selected':
                !isExternalCategory(category) && selected === category.id,
              'nudge-option-card--disabled': isCategoryDisabled(category),
              'nudge-step-category__card-mobile--static':
                isStaticCategory(category),
            }"
            variant="flat"
            rounded="xl"
            :href="category.externalLink || undefined"
            :target="category.externalLink ? '_blank' : undefined"
            :rel="
              category.externalLink ? 'noopener noreferrer nofollow' : undefined
            "
            :role="category.externalLink ? 'link' : 'button'"
            :aria-pressed="
              (
                !isExternalCategory(category) && selected === category.id
              ).toString()
            "
            :ripple="!isCategoryDisabled(category)"
            :aria-disabled="isCategoryDisabled(category) ? 'true' : undefined"
            :tabindex="isCategoryDisabled(category) ? -1 : 0"
            @click="() => handleSelect(category)"
            v-on="keyboardListeners(category)"
          >
            <div class="nudge-step-category__image-mobile">
              <v-img
                :src="category.imageMedium || category.imageSmall"
                :alt="category.verticalHomeTitle ?? category.id ?? ''"
                aspect-ratio="1"
                class="nudge-step-category__img"
                cover
              >
                <template #placeholder>
                  <div class="nudge-step-category__fallback">
                    <v-icon :icon="category.mdiIcon ?? 'mdi-tag'" size="28" />
                  </div>
                </template>

                <template #error>
                  <div class="nudge-step-category__fallback">
                    <v-icon :icon="category.mdiIcon ?? 'mdi-tag'" size="28" />
                  </div>
                </template>
              </v-img>
            </div>
            <p class="nudge-step-category__name-mobile">
              {{ category.verticalHomeTitle ?? category.id }}
            </p>
          </v-card>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useDisplay } from 'vuetify'
import type { NudgeToolCategory } from '~/types/nudge-tool'

const props = defineProps<{
  categories: NudgeToolCategory[]
  selectedCategoryId?: string | null
  isAuthenticated?: boolean
  compact?: boolean
}>()

const emit = defineEmits<{ (event: 'select', categoryId: string): void }>()

const { mobile } = useDisplay()
const selected = ref<string | null>(props.selectedCategoryId ?? null)
const allowDisabledSelection = computed(() => props.isAuthenticated ?? false)

const isCategoryDisabled = (category: NudgeToolCategory) =>
  !allowDisabledSelection.value && category.enabled === false

const isExternalCategory = (category: NudgeToolCategory) =>
  Boolean(category.externalLink)

const isStaticCategory = (category: NudgeToolCategory) =>
  category.id === 'static'

const handleSelect = (category: NudgeToolCategory, toggle?: () => void) => {
  if (isCategoryDisabled(category)) {
    return
  }

  if (isExternalCategory(category)) {
    return
  }

  if (toggle) {
    toggle()
  } else {
    selected.value = category.id ?? null
  }
}

// The card is a `div` with the button role: the browser does not turn the keys into a click.
// A card with an external link is an `<a>`, Enter opens it natively and must not be prevented.
const keyboardListeners = (
  category: NudgeToolCategory,
  toggle?: () => void
): { keydown?: (event: KeyboardEvent) => void } => {
  if (isExternalCategory(category)) {
    return {}
  }

  return {
    keydown: event => {
      if (event.key !== 'Enter' && event.key !== ' ') {
        return
      }

      event.preventDefault()
      handleSelect(category, toggle)
    },
  }
}

watch(
  () => props.selectedCategoryId,
  value => {
    selected.value = value ?? null
  }
)

watch(
  selected,
  value => {
    if (value) {
      emit('select', value)
    }
  },
  { immediate: true }
)
</script>

<style scoped lang="scss">
.nudge-step-category {
  display: flex;
  flex-direction: column;
  gap: clamp(0.5rem, 1.5vw, 1rem);
  padding-bottom: 0px;
  height: 100%;

  &__header {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 6px;
    text-align: center;
  }

  &__title-row {
    display: flex;
    align-items: center;
    gap: 12px;
  }

  &__step {
    display: flex;
    align-items: center;
  }

  &__title {
    font-size: 1.5rem;
    font-weight: 700;
    margin: 0;
  }

  &__subtitle {
    color: rgb(var(--v-theme-text-neutral-secondary));
    margin: 0;
  }

  &__slider {
    display: flex;
    align-items: stretch;
    padding-inline: 4px;
    gap: 10px;
    overflow-y: hidden;

    /* Center the slider and limit width to show max 4 items (4 * 240px + gaps) */
    margin-inline: auto;
    max-width: 980px;
    width: 100%;

    :deep(.v-slide-group__container) {
      align-items: stretch;
      overflow-y: hidden;
    }

    /* Hide disabled arrows */
    :deep(.v-slide-group__prev--disabled),
    :deep(.v-slide-group__next--disabled) {
      opacity: 0;
      pointer-events: none;
    }

    :deep(.v-slide-group__content) {
      gap: 12px;
      padding-block: 4px;
    }
  }

  &__list--mobile {
    display: flex;
    flex-direction: column;
    gap: 8px;
    height: 100%;
    flex-grow: 1;
    overflow-y: auto;
    width: 100%;
    padding-inline: 8px;
    padding-block: 4px;

    /* Custom scrollbar */
    &::-webkit-scrollbar {
      width: 4px;
    }
    &::-webkit-scrollbar-track {
      background: transparent;
    }
    &::-webkit-scrollbar-thumb {
      background: rgba(var(--v-theme-on-surface), 0.2);
      border-radius: 4px;
    }
  }

  &__arrow {
    background: rgba(var(--v-theme-surface-glass-strong), 0.9) !important;
    backdrop-filter: blur(8px);
    color: rgb(var(--v-theme-accent-primary-highlight));
    box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1) !important;
    border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.3) !important;
    transition: all 0.3s ease;
    z-index: 20;
    width: 40px !important;
    height: 40px !important;

    &:hover {
      background: rgb(var(--v-theme-surface-primary-100)) !important;
      transform: scale(1.1);
    }

    &--prev {
      left: 0;
      margin-right: -20px;
    }

    &--next {
      right: 0;
      margin-left: -20px;
    }
  }

  &__card {
    text-align: center;
    padding: 12px 10px;
    height: auto;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    width: 220px;
    box-shadow: none;
    background: transparent !important;
    border: none !important;

    /* Fix centering of content */
    margin: auto 0;

    @media (max-width: 960px) {
      width: 160px;
    }
  }

  &__card-link {
    text-decoration: none;
    color: inherit;
    display: inline-flex;
  }

  &__card--static {
    opacity: 0.8;
    transform: scale(0.75);
    transform-origin: center;
  }

  &__image {
    width: 64px; /* Reduced from 96px for compact height */
    aspect-ratio: 1 / 1;
    border-radius: 12px;
    overflow: hidden;
    background: transparent;
  }

  &__img {
    height: 100%;
  }

  &__fallback {
    display: grid;
    place-items: center;
    height: 100%;
    background: transparent;
    color: rgb(var(--v-theme-primary));
  }

  &__name {
    margin: 0;
    font-weight: 600;
    white-space: normal;
    overflow: hidden;
    text-overflow: ellipsis;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
  }

  &__card-mobile {
    display: flex;
    flex-direction: row;
    align-items: center;
    padding: 8px 12px;
    gap: 16px;
    width: 100%;
    background: transparent !important;
    border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.2) !important;
    min-height: 80px;

    &.nudge-option-card--selected {
      background: rgba(var(--v-theme-primary), 0.08) !important;
      border-color: rgb(var(--v-theme-primary)) !important;
    }

    &--static {
      opacity: 0.8;
    }
  }

  &__card-link-mobile {
    text-decoration: none;
    color: inherit;
    display: block;
    width: 100%;
  }

  &__image-mobile {
    width: 48px;
    height: 48px;
    flex-shrink: 0;
    border-radius: 8px;
    overflow: hidden;
    background: transparent;
  }

  &__name-mobile {
    margin: 0;
    font-weight: 600;
    font-size: 1rem;
    text-align: left;
    flex-grow: 1;
    white-space: normal;
    overflow: hidden;
    text-overflow: ellipsis;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
  }

  &__card.nudge-option-card--disabled {
    cursor: not-allowed;

    .nudge-step-category__img {
      filter: grayscale(1);
      opacity: 0.55;
    }

    /* Full colour: the label keeps AA contrast, the greyed image marks the state */
    .nudge-step-category__name {
      color: rgb(var(--v-theme-text-neutral-secondary));
    }
  }

  @media (max-width: 600px) {
    &__card {
      width: 140px;
      padding: 12px 10px;
      gap: 6px;
    }

    &__image {
      width: 80px;
      border-radius: 10px;
    }

    &__name {
      font-size: 0.95rem;
    }
  }
}

.nudge-step-category--compact {
  gap: clamp(0.75rem, 2.5vw, 1.25rem);
  padding-bottom: 0.5rem;

  .nudge-step-category__slider {
    gap: 6px;

    :deep(.v-slide-group__content) {
      gap: 8px;
    }
  }

  .nudge-step-category__card {
    padding: 10px 12px;
    min-width: 180px;
    max-width: 220px;
    flex-direction: row;
    text-align: left;
    gap: 10px;
  }

  .nudge-step-category__image {
    width: clamp(56px, 8vw, 72px);
    border-radius: 10px;
  }

  .nudge-step-category__name {
    font-size: 0.95rem;
    -webkit-line-clamp: 1;
  }
}
</style>
