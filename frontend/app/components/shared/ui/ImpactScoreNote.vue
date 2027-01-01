<template>
  <span
    class="impact-score-note"
    :class="[
      `impact-score-note--${size}`,
      `impact-score-note--${tone}`,
      { 'impact-score-note--rank': rankOnly },
    ]"
    role="img"
    :aria-label="ariaLabel"
    :title="ariaLabel"
    :data-level="tone"
  >
    <span class="impact-score-note__dot" aria-hidden="true" />
    <template v-if="formattedScore">
      <span class="impact-score-note__value" aria-hidden="true">
        {{ formattedScore }}
      </span>
      <span class="impact-score-note__max" aria-hidden="true">/20</span>
    </template>
    <span
      v-else
      class="impact-score-note__value impact-score-note__value--none"
      aria-hidden="true"
      >–</span
    >
    <span
      v-if="word || size === 'card'"
      class="impact-score-note__word"
      aria-hidden="true"
    >
      {{ word }}
    </span>
    <span v-if="frame" class="impact-score-note__frame" aria-hidden="true">
      {{ frame }}
    </span>
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ImpactScorePositionLevel } from '~/utils/_impact-score-v2'
import { resolveNoteCategoryKey } from '~/utils/_impact-score-note'

// v1 note component (docs/design/note-et-score.md § 2, 3 and 5, choices 13 B and 14): round pastille,
// number in ink, "/20" in secondary ink, level word. The colour carries only the rank in the category
// (`positionLevel`); a level is never shown without its category. Server rendered, CSS only, fixed width
// per size. Wired into the pages since GOU-3885.
export type ImpactScoreNoteSize = 'list' | 'card' | 'header'

const props = defineProps({
  // Score out of 20; null when the product is not rated.
  score: {
    type: Number as PropType<number | null>,
    default: null,
  },
  level: {
    type: String as PropType<ImpactScorePositionLevel | null>,
    default: null,
  },
  // Vertical id ("washing-machine"): its plural name and agreement come from
  // `components.impactScoreNote.categories.<id>`. Unknown id: neutral pastille.
  verticalId: {
    type: String as PropType<string | null>,
    default: null,
  },
  betterThanPercent: {
    type: Number as PropType<number | null>,
    default: null,
  },
  // Rank among the `ratedCount` rated products, 1 = best, ties share it. Header size only: the frame then says
  // "first" instead of "better than 100 %" (GOU-5103).
  position: {
    type: Number as PropType<number | null>,
    default: null,
  },
  ratedCount: {
    type: Number as PropType<number | null>,
    default: null,
  },
  size: {
    type: String as PropType<ImpactScoreNoteSize>,
    default: 'card',
  },
  // Version 3 of the method: "better than X %" is the only scale of words (GOU-5826).
  rankOnly: {
    type: Boolean,
    default: false,
  },
})

const { t, te, n } = useI18n()

const isRated = computed(
  () => typeof props.score === 'number' && Number.isFinite(props.score)
)
// Plural name and agreed words of the category: "caves à vin", "notées", "La mieux classée".
const category = computed(() => {
  const key = resolveNoteCategoryKey(props.verticalId, te)
  return key
    ? {
        category: t(`${key}.name`),
        rated: t(`${key}.rated`),
        first: t(`${key}.first`),
        tiedFirst: t(`${key}.tiedFirst`),
      }
    : null
})

// No level without its category: a level alone renders the neutral pastille.
const tone = computed<ImpactScorePositionLevel | 'neutral' | 'unrated'>(() => {
  if (!isRated.value) return 'unrated'
  return props.level && category.value ? props.level : 'neutral'
})
const rankedLevel = computed(() =>
  tone.value === 'unrated' || tone.value === 'neutral' ? null : tone.value
)

const formattedScore = computed(() =>
  isRated.value
    ? n(props.score as number, {
        maximumFractionDigits: 1,
        minimumFractionDigits: 0,
      })
    : ''
)

// Version 3: short on a card, whole sentence in the header and the accessible label.
const rankPercent = computed(() =>
  rankedLevel.value && typeof props.betterThanPercent === 'number'
    ? n(props.betterThanPercent, { maximumFractionDigits: 0 })
    : ''
)
const rankSentence = computed(() =>
  rankPercent.value
    ? t('components.impactScore.v3.rank', {
        ...category.value,
        percent: rankPercent.value,
      })
    : ''
)

const levelWord = computed(() =>
  rankedLevel.value
    ? t(`components.impactScoreNote.levels.${rankedLevel.value}`)
    : ''
)

// The list size keeps the word in the accessible label and the tooltip only.
const word = computed(() => {
  if (props.size === 'list') return ''
  if (tone.value === 'unrated') return t('components.impactScoreNote.notRated')
  if (props.rankOnly) {
    return props.size === 'card' && rankPercent.value
      ? t('components.impactScore.v3.rankShort', { percent: rankPercent.value })
      : ''
  }
  return levelWord.value
})

// First of its category: `betterThanPercent` is rounded down, so 100 means that no other product is tied.
const firstFrame = computed(() => {
  if (
    props.position !== 1 ||
    typeof props.ratedCount !== 'number' ||
    typeof props.betterThanPercent !== 'number'
  ) {
    return ''
  }
  const key = props.betterThanPercent === 100 ? 'frameFirst' : 'frameTiedFirst'
  return t(`components.impactScoreNote.${key}`, {
    ...category.value,
    count: n(props.ratedCount, { maximumFractionDigits: 0 }),
  })
})

// Header size: the frame sentence of the product page (§ 2). A low score is shown as it is, with its rank.
const frame = computed(() => {
  if (props.size !== 'header' || !rankedLevel.value) return ''
  if (firstFrame.value) return firstFrame.value
  if (props.rankOnly) return rankSentence.value
  if (rankedLevel.value === 'poor') {
    return t('components.impactScoreNote.framePoor', { ...category.value })
  }
  return typeof props.betterThanPercent === 'number'
    ? t('components.impactScoreNote.frameRanked', {
        ...category.value,
        percent: n(props.betterThanPercent, { maximumFractionDigits: 0 }),
      })
    : t('components.impactScoreNote.frame', { ...category.value })
})

const ariaLabel = computed(() => {
  if (!isRated.value) return t('components.impactScoreNote.ariaNotRated')
  const score = formattedScore.value
  if (!rankedLevel.value || props.rankOnly) {
    const label = t('components.impactScoreNote.ariaNeutral', { score })
    const rank = rankedLevel.value ? frame.value || rankSentence.value : ''
    return rank ? `${label} ${rank}` : label
  }
  const params = {
    score,
    level: levelWord.value,
    ...category.value,
  }
  // The header label says the visible sentence. Without a percentage, `ariaLevel` already holds the short frame.
  if (frame.value && typeof props.betterThanPercent === 'number') {
    return t('components.impactScoreNote.ariaFramed', {
      ...params,
      frame: frame.value,
    })
  }
  return typeof props.betterThanPercent === 'number'
    ? t('components.impactScoreNote.ariaRanked', {
        ...params,
        percent: n(props.betterThanPercent, { maximumFractionDigits: 0 }),
      })
    : t('components.impactScoreNote.ariaLevel', params)
})
</script>

<style scoped lang="sass">
.impact-score-note
  --impact-score-note-dot: rgb(var(--v-theme-score-dot-unrated))
  display: inline-flex
  flex-wrap: wrap
  align-items: center
  column-gap: 6px
  box-sizing: border-box
  color: rgb(var(--v-theme-text-primary))
  font-variant-numeric: tabular-nums
  line-height: 1.2
  white-space: nowrap
  vertical-align: middle

.impact-score-note--excellent
  --impact-score-note-dot: rgb(var(--v-theme-score-dot-excellent))
.impact-score-note--good
  --impact-score-note-dot: rgb(var(--v-theme-score-dot-good))
.impact-score-note--fair
  --impact-score-note-dot: rgb(var(--v-theme-score-dot-fair))
.impact-score-note--poor
  --impact-score-note-dot: rgb(var(--v-theme-score-dot-poor))

.impact-score-note__dot
  flex: none
  border-radius: 50%
  background: var(--impact-score-note-dot)

// Not rated: dashed outline, no fill.
.impact-score-note--unrated .impact-score-note__dot
  border: 2px dashed var(--impact-score-note-dot)
  background: transparent

.impact-score-note__value
  font-weight: 700
  letter-spacing: -0.01em

.impact-score-note__value--none,
.impact-score-note__max
  color: rgb(var(--v-theme-text-secondary))

.impact-score-note__word,
.impact-score-note__frame
  flex-basis: 100%
  overflow: hidden
  text-overflow: ellipsis

// Sizes of note-et-score.md § 2. Fixed widths: the note never shifts the layout (CLS).
.impact-score-note--list
  width: 80px
  .impact-score-note__dot
    width: 10px
    height: 10px
  .impact-score-note__value
    font-size: 16px
  .impact-score-note__max
    font-size: 12px

.impact-score-note--card
  width: 140px
  row-gap: 2px
  .impact-score-note__dot
    width: 12px
    height: 12px
  .impact-score-note__value
    font-size: 20px
  .impact-score-note__max
    font-size: 13px
  // Fixed height: the line of the word stays, empty for the neutral note.
  .impact-score-note__word
    min-height: 1.2em
    font-size: 14px
    font-weight: 600

// The rank is longer than a level word, in German above all.
.impact-score-note--card.impact-score-note--rank
  width: max-content
  min-width: 140px
  max-width: 100%
  white-space: normal
  .impact-score-note__word
    flex-basis: auto
    width: 100%

.impact-score-note--header
  width: 280px
  column-gap: 10px
  row-gap: 4px
  white-space: normal
  .impact-score-note__dot
    width: 20px
    height: 20px
  .impact-score-note__value
    font-size: 40px
    line-height: 1
  .impact-score-note__max
    font-size: 18px
  .impact-score-note__word
    font-size: 18px
    font-weight: 700
  .impact-score-note__frame
    font-size: 16px
    color: rgb(var(--v-theme-text-secondary))
</style>
