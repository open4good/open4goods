<template>
  <RoundedCornerCard
    ref="wizardRef"
    surface="strong"
    rounded="xl"
    :elevation="3"
    :hover-elevation="3"
    :accent-corner="'top-left'"
    :corner-variant="isCategoryStep ? 'none' : 'custom'"
    :corner-size="resolvedCornerSize"
    :class="[
      'nudge-wizard',
      {
        'nudge-wizard--content-mode': isContentMode,
        'nudge-wizard--category': isCategoryStep,
        'nudge-wizard--compact': compact,
        'nudge-wizard--reduced-motion': shouldReduceMotion,
        'nudge-wizard--in-page': inPage,
      },
    ]"
    :style="{
      ...wizardStyle,
      transition: inPage
        ? 'none'
        : 'height 0.3s ease-in-out, min-height 0.3s ease-in-out',
    }"
    :selectable="false"
    @click.capture="ignoreDoubleClickOnCategory"
  >
    <template #corner>
      <div
        :class="[
          'nudge-wizard__corner-content',
          {
            'nudge-wizard__corner-content--expanded': isContentMode,
          },
        ]"
      >
        <v-btn
          v-if="!isCategoryStep && categorySummary"
          class="nudge-wizard__corner-summary d-flex flex-column align-center justify-center fill-height pt-1 pb-1"
          variant="text"
          :aria-label="cornerSummaryLabel"
          :ripple="false"
          @click="navigateToCategoryResults"
        >
          <div
            class="nudge-wizard__corner-visual d-flex align-center justify-center"
          >
            <div
              :class="[
                'nudge-wizard__corner-icon',
                {
                  'nudge-wizard__corner-icon--enlarged':
                    shouldEnlargeCornerIcon,
                },
              ]"
              :style="cornerIconDimensions"
            >
              <v-icon :icon="categorySummary.icon" :size="cornerIconSize" />
            </div>
          </div>
          <div
            class="nudge-wizard__corner-text text-center d-flex flex-column align-center"
          >
            <div class="nudge-wizard__corner-count font-weight-bold lh-1">
              {{ animatedMatches }}
            </div>
          </div>
        </v-btn>
      </div>
    </template>
    <template #header>
      <div
        ref="headerRef"
        :style="{ scrollMarginTop: `${SECTION_SCROLL_OFFSET_PX}px` }"
      >
        <NudgeWizardHeader
          :title="currentStepTitle"
          :subtitle="currentStepSubtitle"
          :title-icon="currentStepIcon"
          :accent-corner="isCategoryStep ? undefined : 'top-left'"
          :corner-size="resolvedCornerSize"
        >
          <template #prepend-title>
            <NudgeToolAnimatedIcon
              v-if="isCategoryStep && !inPage"
              class="me-2"
              variant="bounce"
              :frequency-range="[1000, 2500]"
              :max-scale="1.4"
            />
          </template>
        </NudgeWizardHeader>
        <p class="nudge-wizard__status" role="status">{{ categoryStatus }}</p>
      </div>
    </template>

    <div
      v-if="!isCategoryStep"
      ref="progressRef"
      class="nudge-wizard__progress mb-4"
      aria-hidden="true"
    >
      <v-progress-linear
        :indeterminate="loading || Boolean(pendingCategoryId)"
        :model-value="loading || pendingCategoryId ? undefined : 0"
        color="primary"
        rounded
        bar-height="4"
      />
    </div>

    <div
      ref="windowWrapperRef"
      tabindex="-1"
      class="nudge-wizard__window-wrapper"
      :style="windowWrapperStyle"
    >
      <v-window
        v-model="activeStepKey"
        class="nudge-wizard__window"
        :class="{ 'nudge-wizard__window--transitioning': isTransitioning }"
        :touch="false"
        :transition="windowTransition"
        :reverse-transition="windowReverseTransition"
      >
        <v-window-item
          v-for="step in steps"
          :key="step.key"
          :value="step.key"
          :transition="inPage ? false : undefined"
          :reverse-transition="inPage ? false : undefined"
          class="fill-height"
        >
          <div
            :ref="element => setStepRef(element, step.key)"
            class="nudge-wizard__step-content"
            @click="onStepClick"
          >
            <component
              :is="step.component"
              v-bind="step.props"
              @select="selectCategory"
              @update:model-value="(value: unknown) => updateStep(step, value)"
              @continue="goToNext"
              @return-to-category="resetForCategorySelection"
              @retry="retryCategory"
            />
          </div>
        </v-window-item>
      </v-window>
    </div>

    <template #actions>
      <div ref="footerRef" class="nudge-wizard__footer w-100">
        <!-- Left: Previous -->
        <div class="nudge-wizard__footer-left d-flex align-center">
          <transition name="rapid-fade">
            <v-btn
              v-if="hasPreviousStep"
              key="wizard-prev-btn"
              variant="text"
              prepend-icon="mdi-chevron-left"
              class="nudge-wizard__footer-btn"
              :disabled="!hasPreviousStep"
              @click="goToPrevious"
            >
              {{ $t('nudge-tool.actions.previous') }}
            </v-btn>
          </transition>
        </div>

        <!-- Center: Steppers -->
        <div
          class="nudge-wizard__footer-center d-flex justify-start flex-grow-1 ps-4"
        >
          <div
            v-if="progressSteps.length > 1"
            class="nudge-wizard__progress-bubbles"
          >
            <v-tooltip
              v-for="step in progressSteps"
              :key="step.key"
              location="top"
              :text="step.key === 'category' ? step.subtitle : step.title"
            >
              <template #activator="{ props: tooltipProps }">
                <span
                  class="nudge-wizard__progress-bubble-wrapper"
                  v-bind="tooltipProps"
                >
                  <v-btn
                    class="nudge-wizard__progress-bubble"
                    :variant="step.key === activeStepKey ? 'flat' : 'text'"
                    :color="step.key === activeStepKey ? 'primary' : undefined"
                    :aria-label="step.title"
                    :disabled="!canAccessStep(step.key)"
                    icon
                    size="44"
                    @click="() => handleProgressClick(step.key)"
                  >
                    <span class="nudge-wizard__progress-index">{{
                      step.index
                    }}</span>
                  </v-btn>
                </span>
              </template>
            </v-tooltip>
          </div>
        </div>

        <!-- Right: Result Count + Next -->
        <div
          class="nudge-wizard__footer-right d-flex align-center justify-end gap-2"
        >
          <!-- Result Count -->
          <div
            v-if="!isCategoryStep && categoryNavigationTarget"
            class="nudge-wizard__reco-count-wrapper px-2"
          >
            <NuxtLink
              :to="categoryNavigationTarget"
              :aria-label="cornerSummaryLabel"
              class="nudge-wizard__reco-count"
              @click="trackInteraction"
            >
              {{
                $t('nudge-tool.steps.recommendations.total', {
                  count: animatedMatches,
                })
              }}
              <v-icon icon="mdi-arrow-right" size="small" class="ms-1" />
            </NuxtLink>
          </div>
          <div
            v-else-if="!isCategoryStep"
            class="nudge-wizard__reco-count-wrapper px-2"
          >
            <p class="nudge-wizard__reco-count">
              {{
                $t('nudge-tool.steps.recommendations.total', {
                  count: animatedMatches,
                })
              }}
            </p>
          </div>

          <!-- Next Button -->
          <v-btn
            v-if="hasNextStep"
            color="primary"
            variant="flat"
            :disabled="isNextDisabled"
            append-icon="mdi-chevron-right"
            class="nudge-wizard__footer-btn ms-2"
            @click="goToNext"
          >
            {{ $t('nudge-tool.actions.next') }}
          </v-btn>
        </div>
      </div>
    </template>
  </RoundedCornerCard>
</template>

<script setup lang="ts">
import { shallowRef } from 'vue'
import type { ComponentPublicInstance, DeepReadonly } from 'vue'
import {
  useDebounceFn,
  useElementSize,
  usePreferredReducedMotion,
  useWindowSize,
} from '@vueuse/core'
import { useCategories } from '~/composables/categories/useCategories'
import { useAuth } from '~/composables/useAuth'
import {
  useAssistantTracking,
  type AssistantPlacement,
} from '~/composables/useAssistantTracking'
import { resolveListProductPosition } from '~/composables/useListProductClick'
import NudgeWizardHeader from '~/components/nudge-tool/NudgeWizardHeader.vue'
import NudgeToolAnimatedIcon from '~/components/nudge-tool/NudgeToolAnimatedIcon.vue'
import NudgeToolStepLoading from '~/components/nudge-tool/NudgeToolStepLoading.vue'

import {
  NudgeToolStepCategory,
  NudgeToolStepCondition,
  NudgeToolStepRecommendations,
  NudgeToolStepScores,
  NudgeToolStepSubsetGroup,
  RoundedCornerCard,
} from '#components'
import { useDisplay } from 'vuetify'
import type {
  Filter,
  FilterRequestDto,
  NudgeToolConfigDto,
  NudgeToolSubsetGroupDto,
  ProductCardDto,
  ProductCardSearchResponseDto,
  VerticalConfigDto,
  VerticalConfigFullDto,
  VerticalSubsetDto,
} from '~~/shared/api-client'
import type { ProductCardsPayload } from '~~/shared/types/product-cards'
import type { NudgeToolCategory } from '~/types/nudge-tool'
import unknownCategoryIcon from '~/assets/nudge-tool/unknown-category.svg?url'

import { APP_BAR_HEIGHT_PX, SECTION_SCROLL_OFFSET_PX } from '~/constants/scroll'
import { buildCategoryHash } from '~/utils/_category-filter-state'

import {
  buildConditionFilter,
  buildNudgeFilterRequest,
  buildScoreFilters,
} from '~/utils/_nudge-tool-filters'
import type { ProductConditionSelection } from '~/utils/_nudge-tool-filters'
import { buildFilterRequestFromSubsets } from '~/utils/_subset-to-filters'

const props = defineProps<{
  // Where the wizard is shown, for the usage events (GOU-5268).
  placement: AssistantPlacement
  verticals?: readonly DeepReadonly<VerticalConfigDto>[]
  initialFilters?: FilterRequestDto
  initialCategoryId?: string | null
  // The visitor chose `initialCategoryId` on a button of the page that mounts the wizard (GOU-5947): the choice counts
  // in the usage events, and the keyboard focus comes to the wizard.
  initialCategoryChosen?: boolean
  // The visitor has scrolled since that choice: the page stays where they are.
  keepScroll?: boolean
  initialSubsets?: string[]
  assistantConfig?: NudgeToolConfigDto
  assistantCategoryId?: string | null
  compact?: boolean
  // Section of the home page v2 (GOU-4982): no animated emoji on the first step, and the categories of `verticals`
  // at once instead of a card that moves when they arrive. Each step takes its height at once: animated, the end of the
  // move falls more than 500 ms after the click and counts in the CLS (0.4 on the last step at 390 px, GOU-5062).
  inPage?: boolean
}>()

const emit = defineEmits<{ (event: 'navigate', target: string): void }>()

const { t } = useI18n()
const { mobile } = useDisplay()
const { isLoggedIn } = useAuth()
const router = useRouter()
const prefersReducedMotion = usePreferredReducedMotion()
const shouldReduceMotion = computed(
  () => prefersReducedMotion.value === 'reduce'
)

const { fetchCategories, fetchCategoryById, currentCategory } = useCategories()

const categories = useState<VerticalConfigDto[]>('nudge-categories', () =>
  props.inPage ? ([...(props.verticals ?? [])] as VerticalConfigDto[]) : []
)
const selectedCategoryId = ref<string | null>(
  props.assistantCategoryId ?? props.initialCategoryId ?? null
)
const condition = ref<ProductConditionSelection>([])
const selectedScores = ref<string[]>([])
const activeSubsetIds = ref<string[]>(props.initialSubsets ?? [])
const baseFilters = ref<Filter[]>(props.initialFilters?.filters ?? [])
const recommendations = ref<ProductCardDto[]>([])
const totalMatches = ref(0)
const loading = ref(false)
const animatedMatches = ref(0)
const hasFetchedResults = ref(false)

const hasZeroMatches = computed(
  () => hasFetchedResults.value && !loading.value && totalMatches.value === 0
)

const activeStepKey = ref('category')
const previousStepKey = ref<string | null>(null)
const visitedStepKeys = ref<string[]>([])

const { trackAssistantStart, trackAssistantStep, trackAssistantResultClick } =
  useAssistantTracking(() => props.placement)
const trackingContext = () => ({
  step: activeStepKey.value,
  vertical: selectedCategoryId.value,
})
const trackInteraction = () => trackAssistantStart(trackingContext())

const isAssistantMode = computed(() => Boolean(props.assistantConfig))

watch(
  () => props.assistantCategoryId,
  nextValue => {
    if (nextValue !== undefined) {
      selectedCategoryId.value = nextValue ?? null
    }
  }
)

// Full config of the chosen category: the list leaves out `nudgeToolConfig` (`toListEntry` of `useCategories`), which
// gives the questions. Kept here, not in the shared `currentCategory`, which is the category of the page.
const categoryDetail = shallowRef<VerticalConfigFullDto | null>(null)
const pendingCategoryId = ref<string | null>(null)
const hasCategoryError = ref(false)
const hasLoadingStep = ref(false)

const categoryStatus = computed(() => {
  if (pendingCategoryId.value) {
    return t('nudge-tool.steps.category.loading')
  }
  return hasCategoryError.value ? t('nudge-tool.steps.category.error') : ''
})

const selectedCategory = computed(() => {
  // Prefer detailed category if loaded and matching
  const detail = [currentCategory.value, categoryDetail.value].find(
    category => category && category.id === selectedCategoryId.value
  )
  if (detail) {
    return detail
  }
  return (
    categories.value.find(entry => entry.id === selectedCategoryId.value) ??
    null
  )
})

const categoryIcon = computed(
  () => selectedCategory.value?.mdiIcon ?? 'mdi-tag'
)

const nudgeConfig = computed(
  () => props.assistantConfig ?? selectedCategory.value?.nudgeToolConfig
)

const unknownCategory = computed<NudgeToolCategory>(() => ({
  id: 'unknown-category',
  verticalHomeTitle: t('nudge-tool.categories.unknown.title'),
  imageSmall: unknownCategoryIcon,
  imageMedium: unknownCategoryIcon,
  tooltip: t('nudge-tool.categories.unknown.tooltip'),
  externalLink: 'https://www.linkedin.com/company/105517334/',
}))

// A disabled category (hidden launch) can only be chosen by a logged-in user: nobody else sees it.
const displayCategories = computed<NudgeToolCategory[]>(() => [
  ...categories.value.filter(
    category => isLoggedIn.value || category.enabled !== false
  ),
  unknownCategory.value,
])

// useCategories() exposes its state through readonly(): configs read from it are
// DeepReadonly, the assistant config is not; both are only read here.
const subsetGroups = computed<readonly DeepReadonly<NudgeToolSubsetGroupDto>[]>(
  () => {
    const explicit = nudgeConfig.value?.subsetGroups ?? []
    if (explicit.length) {
      return explicit
    }

    const seen = new Set<string>()
    const subsets = nudgeConfig.value?.subsets ?? []

    return subsets
      .map(subset => subset.group)
      .filter((groupId): groupId is string => Boolean(groupId))
      .filter(groupId => {
        if (seen.has(groupId)) {
          return false
        }
        seen.add(groupId)
        return true
      })
      .map(groupId => ({ id: groupId, title: groupId }))
  }
)

const groupedSubsets = computed<
  Record<string, DeepReadonly<VerticalSubsetDto>[]>
>(() => {
  const groups: Record<string, DeepReadonly<VerticalSubsetDto>[]> = {}

  ;(nudgeConfig.value?.subsets ?? []).forEach(subset => {
    const key = subset.group ?? 'default'
    if (!groups[key]) {
      groups[key] = []
    }
    groups[key].push(subset)
  })

  return groups
})

const subsetFilterRequest = computed(() =>
  buildFilterRequestFromSubsets(
    nudgeConfig.value?.subsets ?? [],
    activeSubsetIds.value
  )
)

const scoreFilters = computed(() =>
  buildScoreFilters(nudgeConfig.value?.scores ?? [], selectedScores.value)
)

const conditionFilter = computed(() => buildConditionFilter(condition.value))

const filterRequest = computed<FilterRequestDto>(() => {
  const subsetGroups = subsetFilterRequest.value.filterGroups ?? []
  return buildNudgeFilterRequest(
    baseFilters.value,
    conditionFilter.value,
    scoreFilters.value,
    subsetGroups
  )
})

const isCategoryStep = computed(() => activeStepKey.value === 'category')

const isFadedStep = (key: string | null) =>
  key === 'category' || key === 'loading'

const windowTransition = computed(() => {
  if (isFadedStep(activeStepKey.value) || isFadedStep(previousStepKey.value)) {
    return 'fade-transition'
  }
  return 'slide-x-transition'
})

const windowReverseTransition = computed(() => {
  if (isFadedStep(activeStepKey.value) || isFadedStep(previousStepKey.value)) {
    return 'fade-transition'
  }
  return 'slide-x-reverse-transition'
})

const categorySummary = computed(() => {
  if (!selectedCategory.value || activeStepKey.value === 'category') {
    return null
  }

  return {
    label:
      selectedCategory.value.verticalHomeTitle ??
      selectedCategory.value.id ??
      '',
    image: selectedCategory.value.imageSmall,
    icon: categoryIcon.value,
    alt:
      selectedCategory.value.verticalHomeTitle ??
      selectedCategory.value.id ??
      '',
  }
})

const shouldEnlargeCornerIcon = computed(
  () => isCategoryStep.value || Boolean(categorySummary.value)
)

const categorySlug = computed(() => {
  if (!selectedCategory.value) {
    return null
  }

  const slug =
    selectedCategory.value.verticalHomeUrl?.replace(/^\/+/, '') ??
    selectedCategory.value.id ??
    null

  return slug && slug.trim().length > 0 ? slug : null
})

const categoryHash = computed(() => {
  if (!selectedCategoryId.value) {
    return ''
  }

  const hash = buildCategoryHash({
    filters: filterRequest.value,
    activeSubsets: activeSubsetIds.value.length
      ? activeSubsetIds.value
      : undefined,
  })

  return hash ?? ''
})

const categoryNavigationTarget = computed(() => {
  if (!categorySlug.value) {
    return null
  }

  return categoryHash.value
    ? `/${categorySlug.value}${categoryHash.value}`
    : `/${categorySlug.value}`
})

const cornerSummaryLabel = computed(() => {
  if (!categorySummary.value) {
    return ''
  }

  return t('nudge-tool.actions.viewCategoryResults', {
    category: categorySummary.value.label,
  })
})

type WizardStep = {
  key: string
  component: Component
  props: Record<string, unknown>
  title: string
  subtitle?: string
  icon?: string | null
  onUpdate?: (value: unknown) => void
}

const steps = computed<WizardStep[]>(() => {
  const sequence: WizardStep[] = []

  if (!isAssistantMode.value) {
    sequence.push({
      key: 'category',
      component: NudgeToolStepCategory,
      title: t('nudge-tool.steps.category.title'),
      subtitle: t('nudge-tool.steps.category.subtitle'),
      props: {
        categories: displayCategories.value,
        selectedCategoryId: selectedCategoryId.value,
        isAuthenticated: isLoggedIn.value,
        compact: props.compact ?? false,
      },
    })
  }

  if (hasLoadingStep.value) {
    sequence.push({
      key: 'loading',
      component: NudgeToolStepLoading,
      title: selectedCategory.value?.verticalHomeTitle ?? '',
      subtitle: hasCategoryError.value
        ? t('nudge-tool.steps.category.errorTitle')
        : t('nudge-tool.steps.category.loading'),
      icon: categoryIcon.value,
      props: { failed: hasCategoryError.value },
    })
  }

  let subsetStepNumber = sequence.length + 1

  subsetGroups.value.forEach(group => {
    const subsets = groupedSubsets.value[group.id ?? ''] ?? []
    if (!subsets.length) {
      return
    }

    sequence.push({
      key: `group-${group.id}`,
      component: NudgeToolStepSubsetGroup,
      title: group.title ?? '',
      subtitle: group.description ?? t('nudge-tool.steps.subset.subtitle'),
      icon: group.mdiIcon ?? 'mdi-format-list-bulleted',
      props: {
        group,
        subsets,
        modelValue: activeSubsetIds.value,
        stepNumber: subsetStepNumber,
        categoryIcon: selectedCategory.value?.mdiIcon,
        categoryLabel:
          selectedCategory.value?.verticalHomeTitle ??
          selectedCategory.value?.id ??
          '',
        isZeroResults: hasZeroMatches.value,
      },
      onUpdate: value => (activeSubsetIds.value = value as string[]),
    })

    subsetStepNumber += 1
  })

  // Scores step moved after subset groups (Distance, Budget, etc.)
  if ((nudgeConfig.value?.scores?.length ?? 0) > 0) {
    const rawScores = nudgeConfig.value?.scores ?? []
    const availableScores = rawScores.filter(score => {
      // Hide if explicitly disabled in conf
      if (score.disabled) {
        return false
      }

      // Hide if composed scores return 0 results (i.e. not present in vertical aggregatedScores)
      const aggScores = selectedCategory.value?.aggregatedScores
      if (aggScores && score.scoreName) {
        // Handle set or array
        const hasScore =
          aggScores instanceof Set
            ? aggScores.has(score.scoreName)
            : Array.isArray(aggScores) && aggScores.includes(score.scoreName)

        if (!hasScore) {
          return false
        }
      }

      return true
    })

    if (availableScores.length > 0) {
      sequence.push({
        key: 'scores',
        component: NudgeToolStepScores,
        title: t('nudge-tool.steps.scores.title'),
        subtitle: t('nudge-tool.steps.scores.subtitle'),
        icon: 'mdi-earth',
        props: {
          modelValue: selectedScores.value,
          scores: availableScores,
          isZeroResults: hasZeroMatches.value,
        },
        onUpdate: value => (selectedScores.value = value as string[]),
      })
    }
  }

  sequence.push({
    key: 'condition',
    component: NudgeToolStepCondition,
    title: t('nudge-tool.steps.condition.title'),
    subtitle: t('nudge-tool.steps.condition.subtitle'),
    icon: 'mdi-compare-horizontal',
    props: {
      modelValue: condition.value,
      compact: props.compact ?? false,
      isZeroResults: hasZeroMatches.value,
    },
    onUpdate: value => {
      condition.value = value as ProductConditionSelection
    },
  })

  sequence.push({
    key: 'recommendations',
    component: NudgeToolStepRecommendations,
    title: t('nudge-tool.steps.recommendations.title'),
    subtitle: t('nudge-tool.steps.recommendations.subtitle'),
    icon: 'mdi-lightbulb-on',
    props: {
      products: recommendations.value,
      popularAttributes: selectedCategory.value?.popularAttributes,
      loading: loading.value,
      keepProducts: props.inPage,
    },
  })

  return sequence
})

const updateStep = (step: WizardStep, value: unknown) => {
  trackInteraction()
  step.onUpdate?.(value)
}

const onStepClick = (event: MouseEvent) => {
  if (resolveListProductPosition(event)) {
    trackAssistantResultClick(trackingContext())
  }
}

const currentStep = computed(() =>
  steps.value.find(step => step.key === activeStepKey.value)
)

const currentStepTitle = computed(() => currentStep.value?.title ?? '')
const currentStepSubtitle = computed(() => currentStep.value?.subtitle ?? '')
const currentStepIcon = computed(() => currentStep.value?.icon ?? null)

watch(
  activeStepKey,
  next => {
    if (!visitedStepKeys.value.includes(next)) {
      visitedStepKeys.value = [...visitedStepKeys.value, next]
    }
  },
  { immediate: true }
)

watch(
  steps,
  allSteps => {
    const firstStepKey = allSteps[0]?.key
    if (!allSteps.find(step => step.key === activeStepKey.value)) {
      activeStepKey.value = firstStepKey ?? 'recommendations'
    }

    const validKeys = allSteps.map(step => step.key)
    visitedStepKeys.value = visitedStepKeys.value.filter(key =>
      validKeys.includes(key)
    )
    if (!visitedStepKeys.value.length && firstStepKey) {
      visitedStepKeys.value = [firstStepKey]
    }
  },
  { immediate: true, deep: true }
)

// The element that scrolls when a dialog holds the wizard directly; none elsewhere, where the page scrolls.
const dialogFrame = shallowRef<HTMLElement | null>(null)

onMounted(() => {
  const parent = headerRef.value?.closest('.nudge-wizard')?.parentElement
  dialogFrame.value = parent?.matches('.v-dialog > .v-overlay__content')
    ? parent
    : null
})

// A step the visitor asked for may be shorter than the one they leave, or start above the screen: its title comes back
// under the fixed bar. A title already on screen moves nothing, and a step that opens by itself never calls this
// (GOU-5206). In a dialog, the dialog scrolls and not the page: its edges replace the bar and the screen (GOU-5211).
const showStepTitle = async () => {
  await nextTick()
  const header = headerRef.value
  const title = header?.querySelector('h2')
  if (!header || !title) {
    return
  }

  const behavior = shouldReduceMotion.value ? 'auto' : 'smooth'
  const { top, bottom } = title.getBoundingClientRect()

  if (dialogFrame.value) {
    const frame = dialogFrame.value.getBoundingClientRect()
    if (top < frame.top || bottom > frame.bottom) {
      dialogFrame.value.scrollTo({ top: 0, behavior })
    }
    return
  }

  if (top >= APP_BAR_HEIGHT_PX && bottom <= window.innerHeight) {
    return
  }

  header.scrollIntoView({ behavior, block: 'start' })
}

const goToNext = () => {
  if (isNextDisabled.value) {
    return
  }

  const index = steps.value.findIndex(step => step.key === activeStepKey.value)
  const nextStep = steps.value[index + 1]
  if (nextStep) {
    trackAssistantStep(trackingContext())
    activeStepKey.value = nextStep.key
    void showStepTitle()
  }
}

const goToPrevious = () => {
  const index = steps.value.findIndex(step => step.key === activeStepKey.value)
  const previousStep = steps.value[index - 1]
  if (previousStep) {
    trackInteraction()
    if (previousStep.key === 'category') {
      resetForCategorySelection()
    } else {
      activeStepKey.value = previousStep.key
      void showStepTitle()
    }
  }
}

const navigateToCategoryResults = () => {
  if (!categoryNavigationTarget.value) {
    return
  }

  trackInteraction()
  emit('navigate', categoryNavigationTarget.value)
  void router.push(categoryNavigationTarget.value)
}

const getFirstContentStepKey = () =>
  steps.value.find(step => step.key !== 'category' && step.key !== 'loading')
    ?.key

const CATEGORY_DETAIL_TIMEOUT_MS = 10000
let lastSelection = 0

const loadCategoryDetail = async (categoryId: string) => {
  let timer: ReturnType<typeof setTimeout> | undefined
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(
      () => reject(new Error('Category detail timeout')),
      CATEGORY_DETAIL_TIMEOUT_MS
    )
  })

  try {
    return await Promise.race([fetchCategoryById(categoryId), timeout])
  } finally {
    clearTimeout(timer)
  }
}

// The first question is known once the config of the category is there. Until then the wizard shows the `loading` step,
// at once: a height that changes later would move the page. On failure that step offers to try again.
const onCategorySelect = async (
  categoryId: string,
  focusOptions: FocusOptions = { preventScroll: true }
) => {
  if (isAssistantMode.value || pendingCategoryId.value === categoryId) {
    return
  }

  lastSelection += 1
  const selection = lastSelection
  selectedCategoryId.value = categoryId
  pendingCategoryId.value = null
  hasCategoryError.value = false

  if (!selectedCategory.value?.nudgeToolConfig) {
    pendingCategoryId.value = categoryId
    hasLoadingStep.value = true
    activeStepKey.value = 'loading'

    const detail = await loadCategoryDetail(categoryId).catch(() => null)
    if (selection !== lastSelection) {
      return
    }
    pendingCategoryId.value = null
    if (!detail) {
      hasCategoryError.value = true
      return
    }
    categoryDetail.value = detail
  }

  // Left on the frame by "Try again": the focus follows to the question.
  const hasFocusOnFrame = document.activeElement === windowWrapperRef.value
  activeStepKey.value = getFirstContentStepKey() ?? activeStepKey.value

  // Removed once the question is on screen: without its current item, `v-window` goes back to the first one.
  await nextTick()
  if (selection === lastSelection) {
    hasLoadingStep.value = false
    if (hasFocusOnFrame) {
      headerRef.value?.querySelector('h2')?.focus(focusOptions)
    }
  }
}

const selectCategory = (categoryId: string) => {
  // The step also emits the category it is mounted with (category page): not a choice of the visitor.
  const isChoice = categoryId !== selectedCategoryId.value
  if (isChoice) {
    trackAssistantStep({ step: 'category', vertical: categoryId })
  }
  void onCategorySelect(categoryId)
  if (isChoice || !props.keepScroll) {
    void showStepTitle()
  }
}

// The second click of a double click on a category lands on what took its place, such as the bubble that goes back to
// the categories: it does nothing.
// The first click may come from a button the wizard has just replaced (`initialCategoryChosen`).
let clickStartedOnCategories = props.initialCategoryChosen
const ignoreDoubleClickOnCategory = (event: MouseEvent) => {
  if (event.detail > 1 && clickStartedOnCategories && !isCategoryStep.value) {
    event.stopPropagation()
    event.preventDefault()
    return
  }
  if (event.detail <= 1) {
    clickStartedOnCategories = isCategoryStep.value
  }
}

// The frame keeps the focus while the category loads, then `onCategorySelect` gives it to the question.
const takeOverChoice = async () => {
  trackAssistantStep({ step: 'category', vertical: props.initialCategoryId })
  await nextTick()
  // Not from another part of the page, where the visitor may have gone while the code of the wizard was on its way.
  if (document.activeElement?.contains(headerRef.value ?? null)) {
    const target = pendingCategoryId.value
      ? windowWrapperRef.value
      : headerRef.value?.querySelector('h2')
    target?.focus({ preventScroll: true })
  }
  if (!props.keepScroll) {
    void showStepTitle()
  }
}

const retryCategory = () => {
  if (selectedCategoryId.value) {
    trackInteraction()
    // The button leaves with the error: the focus stays in the wizard, on the frame that holds every step.
    windowWrapperRef.value?.focus({ preventScroll: true })
    void onCategorySelect(selectedCategoryId.value, { preventScroll: false })
  }
}

const fetchRecommendations = async () => {
  if (!selectedCategoryId.value) {
    return
  }

  loading.value = true

  try {
    const hasFilters =
      (filterRequest.value.filters?.length ?? 0) > 0 ||
      (filterRequest.value.filterGroups?.length ?? 0) > 0

    const response = await $fetch<ProductCardSearchResponseDto>(
      '/api/products/cards',
      {
        method: 'POST',
        body: {
          verticalId: selectedCategoryId.value,
          pageNumber: 0,
          pageSize: 3,
          sort: {
            sorts: [{ field: 'scores.ECOSCORE.value', order: 'desc' }],
          },
          filters: hasFilters ? filterRequest.value : undefined,
        } satisfies ProductCardsPayload,
      }
    )

    recommendations.value = response.products?.data ?? []
    totalMatches.value = response.products?.page?.totalElements ?? 0
    hasFetchedResults.value = true
  } finally {
    loading.value = false
  }
}

const debouncedFetch = useDebounceFn(fetchRecommendations, 250)

watch(
  () => [filterRequest.value, selectedCategoryId.value],
  () => {
    debouncedFetch()
  },
  { deep: true }
)

let animationFrame: number | null = null

watch(
  totalMatches,
  next => {
    if (!import.meta.client) {
      animatedMatches.value = next
      return
    }

    if (animationFrame != null) {
      cancelAnimationFrame(animationFrame)
    }

    const startValue = animatedMatches.value
    const delta = next - startValue
    const duration = 450
    const startTime = performance.now()

    const step = (timestamp: number) => {
      const progress = Math.min((timestamp - startTime) / duration, 1)
      animatedMatches.value = Math.round(startValue + delta * progress)

      if (progress < 1) {
        animationFrame = requestAnimationFrame(step)
      } else {
        animationFrame = null
      }
    }

    animationFrame = requestAnimationFrame(step)
  },
  { immediate: true }
)

const hydrateCategories = async () => {
  if (categories.value.length) {
    return
  }

  const result = await fetchCategories()
  categories.value = result
}

const hasPreviousStep = computed(() => {
  const index = steps.value.findIndex(step => step.key === activeStepKey.value)
  return index > 0
})

const hasNextStep = computed(() => {
  if (activeStepKey.value === 'category') {
    return false
  }

  const index = steps.value.findIndex(step => step.key === activeStepKey.value)
  return index >= 0 && index < steps.value.length - 1
})

const isNextDisabled = computed(() => {
  if (activeStepKey.value === 'category') {
    return !selectedCategoryId.value
  }

  return activeStepKey.value === 'loading' || hasZeroMatches.value
})

const canAccessStep = (stepKey: string) =>
  visitedStepKeys.value.includes(stepKey)

const progressSteps = computed(() =>
  steps.value
    .map((step, index) => ({
      key: step.key,
      title: step.title,
      subtitle: step.subtitle ?? '',
      index: index + 1,
    }))
    .filter(step => visitedStepKeys.value.includes(step.key))
)

const handleProgressClick = (stepKey: string) => {
  if (!canAccessStep(stepKey)) {
    return
  }

  trackInteraction()
  activeStepKey.value = stepKey
  void showStepTitle()
}

const windowTransitionDurationMs = 0

const resetCategorySelectionState = () => {
  if (isAssistantMode.value) {
    return
  }

  // A detail still on its way no longer opens anything.
  lastSelection += 1
  pendingCategoryId.value = null
  hasCategoryError.value = false
  hasLoadingStep.value = false
  selectedCategoryId.value = null
  selectedScores.value = []
  activeSubsetIds.value = []
  condition.value = []
  recommendations.value = []
  totalMatches.value = 0
  hasFetchedResults.value = false
  visitedStepKeys.value = ['category']
  // Keep locked heights intact so returning to the wizard keeps the layout stable
}

let resetTimeout: ReturnType<typeof setTimeout> | null = null

const clearResetTimeout = () => {
  if (resetTimeout) {
    clearTimeout(resetTimeout)
    resetTimeout = null
  }
}

const scheduleCategoryReset = () => {
  clearResetTimeout()
  resetTimeout = setTimeout(() => {
    resetCategorySelectionState()
    resetTimeout = null
  }, windowTransitionDurationMs)
}

const resetForCategorySelection = () => {
  if (isAssistantMode.value) {
    return
  }

  activeStepKey.value = 'category'
  scheduleCategoryReset()
  void showStepTitle()
}

watch(
  activeStepKey,
  (next, previous) => {
    previousStepKey.value = previous ?? null

    if (next === 'category' && previous !== 'category') {
      scheduleCategoryReset()
      return
    }

    if (next !== 'category') {
      clearResetTimeout()
      // Lock current height as base if moving from category to content
      if (previous === 'category') {
        lockedContentHeight.value = categoryHeight.value
      }
    }
  },
  { flush: 'pre' }
)

onMounted(async () => {
  await hydrateCategories()

  if (selectedCategoryId.value && !selectedCategory.value) {
    selectedCategoryId.value =
      categories.value.find(cat => cat.id === selectedCategoryId.value)?.id ??
      null
  }

  if (props.initialCategoryId) {
    const opening = isCategoryStep.value
      ? onCategorySelect(props.initialCategoryId)
      : undefined
    if (props.initialCategoryChosen) {
      void takeOverChoice()
    }
    if (opening) {
      await opening
    }
  }

  debouncedFetch()
})

const headerRef = ref<HTMLElement>()
const progressRef = ref<HTMLElement>()
const windowWrapperRef = ref<HTMLElement>()
const footerRef = ref<HTMLElement>()
const activeStepRef = ref<HTMLElement | null>(null)
const stepRefs = ref<Record<string, HTMLElement | null>>({})

const { height: headerHeight } = useElementSize(headerRef)
const { height: progressHeight } = useElementSize(progressRef)
const { height: footerHeight } = useElementSize(footerRef)
const { height: viewportHeight } = useWindowSize()
const { height: activeStepHeight } = useElementSize(activeStepRef)

const isContentMode = computed(() => activeStepKey.value !== 'category')

const WIZARD_MIN_HEIGHT = 300
const CATEGORY_HEIGHT_OFFSET = 275
const WINDOW_MIN_HEIGHT = 370
const VIEWPORT_PADDING = 32

const wizardRef = ref<HTMLElement>()
const wizardPadding = ref(0)
const windowWrapperPadding = ref(0)
const lockedContentHeight = ref<number | null>(null)
const lastViewportHeight = ref<number | null>(null)

const setStepRef = (
  element: Element | ComponentPublicInstance | null,
  key: string
) => {
  const resolved =
    element && '$el' in element
      ? (element.$el as HTMLElement | null)
      : (element as HTMLElement | null)

  if (!resolved) {
    stepRefs.value[key] = null
    if (activeStepKey.value === key) {
      activeStepRef.value = null
    }
    return
  }

  stepRefs.value[key] = resolved
  if (activeStepKey.value === key) {
    activeStepRef.value = resolved
  }
}

const isTransitioning = ref(false)

watch(
  activeStepKey,
  key => {
    activeStepRef.value = stepRefs.value[key] ?? null
    isTransitioning.value = true
    setTimeout(() => {
      isTransitioning.value = false
    }, 550)
  },
  { flush: 'post' }
)

const updateLayoutPadding = () => {
  if (!import.meta.client) {
    return
  }

  const wizardEl =
    wizardRef.value && '$el' in wizardRef.value
      ? (wizardRef.value.$el as HTMLElement)
      : (wizardRef.value as HTMLElement | null)

  const wrapperEl = windowWrapperRef.value

  if (
    !wizardEl ||
    !wrapperEl ||
    !(wizardEl instanceof Element) ||
    !(wrapperEl instanceof Element)
  ) {
    return
  }

  const wizardStyles = getComputedStyle(wizardEl)
  const wrapperStyles = getComputedStyle(wrapperEl)

  wizardPadding.value =
    Number.parseFloat(wizardStyles.paddingTop) +
    Number.parseFloat(wizardStyles.paddingBottom)
  windowWrapperPadding.value =
    Number.parseFloat(wrapperStyles.paddingTop) +
    Number.parseFloat(wrapperStyles.paddingBottom)
}

onMounted(() => {
  updateLayoutPadding()
  lastViewportHeight.value = viewportHeight.value
})

watch(
  [viewportHeight, isCategoryStep],
  async () => {
    await nextTick()
    updateLayoutPadding()
  },
  { flush: 'post' }
)

const baseSpacing = computed(
  () =>
    headerHeight.value +
    progressHeight.value +
    footerHeight.value +
    wizardPadding.value +
    windowWrapperPadding.value
)

const clampHeight = (height: number) => {
  if (activeStepKey.value === 'recommendations') {
    return Math.max(height, WIZARD_MIN_HEIGHT)
  }
  const maxHeight = Math.max(
    viewportHeight.value - VIEWPORT_PADDING,
    WIZARD_MIN_HEIGHT
  )
  return Math.min(Math.max(height, WIZARD_MIN_HEIGHT), maxHeight)
}

const baseTotalHeight = computed(() => {
  const windowHeight = Math.max(activeStepHeight.value, WINDOW_MIN_HEIGHT)
  return baseSpacing.value + windowHeight
})

const categoryHeight = computed(() => {
  if (mobile.value) {
    return clampHeight(baseTotalHeight.value)
  }
  return clampHeight(baseTotalHeight.value - CATEGORY_HEIGHT_OFFSET)
})

watch(
  [isContentMode, viewportHeight, baseTotalHeight],
  async () => {
    if (props.compact || !isContentMode.value) {
      lockedContentHeight.value = null
      lastViewportHeight.value = viewportHeight.value
      return
    }

    const viewportChanged = lastViewportHeight.value !== viewportHeight.value

    // Always update if we're in content mode and height is unset or viewport changed
    // OR if we seeded it (non-null) but need to transition to the actual content height
    if (
      lockedContentHeight.value === null ||
      viewportChanged ||
      (isContentMode.value &&
        lockedContentHeight.value !== clampHeight(baseTotalHeight.value))
    ) {
      await nextTick()
      lockedContentHeight.value = clampHeight(baseTotalHeight.value)
      lastViewportHeight.value = viewportHeight.value
    }
  },
  { flush: 'post', immediate: true }
)

const wizardStyle = computed(() => {
  if (props.compact) {
    return undefined
  }

  if (isCategoryStep.value) {
    return {
      height: `${categoryHeight.value}px`,
      minHeight: `${categoryHeight.value}px`,
    }
  }

  if (!lockedContentHeight.value) {
    return undefined
  }

  // The computed height leaves out the gaps of the card. Elsewhere the step scrolls by these few pixels; in a dialog
  // they would push the last controls out of the card (GOU-5211).
  if (dialogFrame.value && activeStepKey.value === 'recommendations') {
    return { minHeight: `${lockedContentHeight.value}px` }
  }

  return {
    height: `${lockedContentHeight.value}px`,
    minHeight: `${lockedContentHeight.value}px`,
  }
})

const windowWrapperStyle = computed(() => {
  if (props.compact) {
    const reservedSpace =
      headerHeight.value + progressHeight.value + footerHeight.value + 64
    const availableHeight = Math.max(
      viewportHeight.value - reservedSpace,
      WIZARD_MIN_HEIGHT
    )
    const maxHeight = Math.min(availableHeight, 420)
    return {
      maxHeight: `${maxHeight}px`,
    }
  }

  return undefined
})

const resolvedCornerSize = computed(() => (isContentMode.value ? 'xl' : 'lg'))

const cornerIconScaleFactor = 1.3
const baseCornerIconSize = 26
const contentCornerIconSize = 30
const cornerIconWrapperSize = 40

const cornerIconSize = computed(() => {
  if (shouldEnlargeCornerIcon.value) {
    return Math.round(baseCornerIconSize * cornerIconScaleFactor)
  }

  return isContentMode.value ? contentCornerIconSize : baseCornerIconSize
})

const cornerIconDimensions = computed(() => {
  const wrapperSize = shouldEnlargeCornerIcon.value
    ? Math.round(cornerIconWrapperSize * cornerIconScaleFactor)
    : cornerIconWrapperSize

  return {
    width: `${wrapperSize}px`,
    height: `${wrapperSize}px`,
  }
})
</script>

<style scoped lang="scss">
.nudge-wizard__stepper :deep(.v-stepper-window) {
  display: none !important;
}

/* In a dialog, the products are taller than the screen: the whole card scrolls, down to its last controls (GOU-5211). */
:global(.v-dialog > .v-overlay__content:has(> .nudge-wizard)) {
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
}

/* Not nested above: Vue drops what follows `:global()`. */
:global(.v-dialog > .v-overlay__content > .nudge-wizard) {
  flex: none;
}

.nudge-wizard {
  position: relative;
  padding: clamp(1.5rem, 3vw, 2rem);
  width: 100%;
  max-width: none;
  display: flex;
  flex-direction: column;
  transition:
    height 280ms cubic-bezier(0.4, 0, 0.2, 1),
    min-height 280ms cubic-bezier(0.4, 0, 0.2, 1);

  /* Read by assistive technologies only. */
  &__status {
    position: absolute;
    width: 1px;
    height: 1px;
    margin: -1px;
    overflow: hidden;
    clip-path: inset(50%);
    white-space: nowrap;
  }

  &__corner-content {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    width: 100%;
    height: 100%;
    text-align: center;
    line-height: 1.1;
    transition:
      transform 300ms ease,
      opacity 260ms ease;

    &--expanded {
      transform: translateY(2px) scale(1.04);
    }
  }

  &__corner-summary {
    gap: 2px;
    width: 100%;
    height: 100%;
    min-width: 0;
    padding-inline: 4px;
    text-transform: none;
    /* The corner is a pale tint of the card: white was at about 1.6:1 in light (GOU-4982). */
    color: rgb(var(--v-theme-text-neutral-strong));

    :deep(.v-btn__content) {
      width: 100%;
      display: flex;
      flex-direction: column;
      gap: 6px;
    }

    :deep(.v-btn__overlay) {
      display: none;
    }
  }

  &__corner-visual {
    gap: 8px;
  }

  &__corner-avatar {
    border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.35);
    box-shadow: 0 6px 20px rgba(var(--v-theme-shadow-primary-600), 0.12);
  }

  &__corner-icon {
    width: 40px;
    height: 40px;
    display: grid;
    place-items: center;
    /* Removed background and border as per new design */
    /* background: rgba(var(--v-theme-hero-gradient-mid), 0.22); */
    /* box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.4); */

    &--enlarged {
      /* border-radius: 20px; */
    }
  }

  &__corner-text {
    line-height: 1.2;
  }

  &__corner-count {
    font-size: clamp(1.2rem, 3vw, 1.5rem);
    line-height: 1;
  }

  &__stepper {
    width: 100%;
    min-width: 0;
  }

  &__progress {
    width: 100%;
    margin-top: 8px;
    margin-bottom: 8px;
    height: 4px; /* fixed height layout space */
  }

  &__window {
    flex: 1;
    display: flex;
    flex-direction: column;
    justify-content: center;
    overflow-y: auto;
    height: 100%;

    :deep(.v-window__container) {
      align-items: stretch;
    }

    :deep(.v-window-item) {
      display: flex;
      align-items: flex-start;
      justify-content: center;
    }
  }

  &__step-content {
    width: 100%;
    margin: auto;
  }

  &__window-wrapper {
    width: 100%;
    overflow-x: hidden;
    overflow-y: auto;
    display: flex;
    align-items: flex-start;
    justify-content: center;
    padding: clamp(0.5rem, 1vw, 1rem) 0;
    flex-grow: 1; /* Allow it to fill the fixed height */
    min-height: 0; /* Enable shrinking below content size */
  }

  &__footer {
    display: grid;
    grid-template-columns: auto 1fr auto;
    gap: 12px;
    margin-top: 4px;
    align-items: center;

    @media (max-width: 960px) {
      grid-template-columns: 1fr;
      justify-items: center;
      gap: 16px;
      text-align: center;
    }
  }

  &__progress-bubbles {
    display: flex;
    gap: 10px;
    align-items: center;
    flex-wrap: wrap;
  }

  &__progress-bubble-wrapper {
    display: inline-flex;
  }

  &__progress-bubble {
    min-width: 44px;
    min-height: 44px;
    border-radius: 50%;
    box-shadow: none;
    border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.4);
    transition:
      transform 140ms ease,
      border-color 140ms ease;

    &:hover:not(.v-btn--disabled) {
      transform: translateY(-2px);
      border-color: rgba(var(--v-theme-border-primary-strong), 0.7);
    }
  }

  &__progress-index {
    font-weight: 700;
    font-size: 0.95rem;
    color: currentColor;
  }

  &__footer-actions {
    display: flex;
    justify-content: flex-end;
    gap: 10px;
    flex-wrap: wrap;

    @media (max-width: 960px) {
      justify-content: space-between;
    }
  }

  &__footer-btn {
    font-weight: 700;
  }

  &__reco-count-wrapper {
    display: flex;
    align-items: center;
  }

  &__reco-count {
    color: rgb(var(--v-theme-text-neutral-secondary));
    text-decoration: none;
    font-size: 0.9rem;
    display: inline-flex;
    align-items: center;
    transition: color 0.2s;
    margin: 0;

    &:hover {
      color: rgb(var(--v-theme-primary));
      text-decoration: underline;
    }
  }
}

.nudge-wizard--content-mode .nudge-wizard__corner-content {
  transform: translateY(2px) scale(1.04);
}

.nudge-wizard--category {
  .nudge-wizard__window {
    justify-content: flex-start;
    overflow-y: hidden;

    :deep(.v-window__container) {
      align-items: stretch;
      height: 100%;
    }

    :deep(.v-window-item) {
      align-items: stretch;
      justify-content: flex-start;
      height: 100%;
    }
  }

  .nudge-wizard__step-content {
    margin-block: 0;
    height: 100%;
    display: flex;
    flex-direction: column;
  }

  .nudge-wizard__window-wrapper {
    padding-block: clamp(0.25rem, 0.6vw, 0.5rem);
    height: 100%;
  }
}

.nudge-wizard--reduced-motion {
  transition: none;
}

/* Without animation, Vue still shows the former step for a few frames, in the flow above the new one (GOU-5113). */
.nudge-wizard--in-page
  .nudge-wizard__window
  :deep(.v-window-item:not(.v-window-item--active)) {
  display: none;
}

.nudge-wizard--compact {
  padding: clamp(1rem, 2.5vw, 1.5rem);

  .nudge-wizard__progress {
    margin-top: 4px;
    margin-bottom: 4px;
  }

  .nudge-wizard__window-wrapper {
    padding: clamp(0.25rem, 0.8vw, 0.6rem) 0;
  }

  .nudge-wizard__window :deep(.v-window__container) {
    align-items: stretch;
  }
}

.nudge-wizard__window--transitioning {
  overflow-y: hidden !important;
}

.rapid-fade-enter-active,
.rapid-fade-leave-active {
  transition: opacity 0.15s ease-out;
}

.rapid-fade-enter-from,
.rapid-fade-leave-to {
  opacity: 0;
}
</style>
