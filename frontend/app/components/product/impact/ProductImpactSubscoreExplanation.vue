<template>
  <section v-if="hasContent" class="impact-subscore-explanation">
    <div
      v-if="hasImportance"
      class="impact-subscore-explanation__section impact-subscore-explanation__section--importance"
    >
      <h5 class="impact-subscore-explanation__title">
        {{ importanceTitle }}
      </h5>
      <p class="impact-subscore-explanation__paragraph">
        {{ importanceDescription }}
      </p>
    </div>

    <v-expansion-panels
      v-if="hasEducationalPanels"
      class="impact-subscore-explanation__accordion"
      variant="accordion"
      density="compact"
      multiple
    >
      <v-expansion-panel v-if="hasReadIndicatorContent">
        <v-expansion-panel-title
          class="impact-subscore-explanation__accordion-title"
        >
          {{ readIndicatorTitle }}
        </v-expansion-panel-title>
        <v-expansion-panel-text>
          <ul
            v-if="readIndicatorHighlights.length"
            class="impact-subscore-explanation__bullet-list"
          >
            <li
              v-for="item in readIndicatorHighlights"
              :key="item.id"
              class="impact-subscore-explanation__bullet-item"
            >
              <v-icon
                :icon="mdiCheckCircleOutline"
                size="18"
                class="impact-subscore-explanation__bullet-icon"
              />
              <!-- eslint-disable vue/no-v-html -->
              <span v-html="item.text" />
              <!-- eslint-enable vue/no-v-html -->
            </li>
          </ul>
          <p
            v-for="(paragraph, index) in readIndicatorDetails"
            :key="`detail-${index}`"
            class="impact-subscore-explanation__paragraph"
          >
            {{ paragraph }}
          </p>
        </v-expansion-panel-text>
      </v-expansion-panel>

      <v-expansion-panel v-if="statisticalMethodItems.length">
        <v-expansion-panel-title
          class="impact-subscore-explanation__accordion-title"
        >
          {{ statisticalMethodTitle }}
        </v-expansion-panel-title>
        <v-expansion-panel-text>
          <ul class="impact-subscore-explanation__bullet-list">
            <li
              v-for="(item, index) in statisticalMethodItems"
              :key="`method-${index}`"
              class="impact-subscore-explanation__bullet-item"
            >
              <v-icon
                :icon="mdiChartBellCurve"
                size="18"
                class="impact-subscore-explanation__bullet-icon"
              />
              <span>{{ item }}</span>
            </li>
          </ul>
          <v-card
            v-if="statisticalMethodInfo"
            variant="tonal"
            class="impact-subscore-explanation__info-card"
          >
            <div class="impact-subscore-explanation__info-card-content">
              <p class="impact-subscore-explanation__info-title">
                {{ statisticalMethodInfo.title }}
              </p>
              <p class="impact-subscore-explanation__info-body">
                {{ statisticalMethodInfo.body }}
              </p>
            </div>
          </v-card>
          <v-btn
            variant="text"
            color="action-secondary"
            size="small"
            class="impact-subscore-explanation__method-link"
            :href="methodologyUrl"
            target="_blank"
            rel="noopener noreferrer"
            :aria-label="t('product.impact.methodologyLinkAria')"
          >
            {{ t('product.impact.methodologyLink') }}
          </v-btn>
        </v-expansion-panel-text>
      </v-expansion-panel>
    </v-expansion-panels>

    <dl v-if="infoItems.length" class="impact-subscore-explanation__list">
      <div
        v-for="item in infoItems"
        :key="item.label"
        class="impact-subscore-explanation__row"
      >
        <dt class="impact-subscore-explanation__term">{{ item.label }}</dt>
        <dd class="impact-subscore-explanation__value">{{ item.value }}</dd>
      </div>
    </dl>

    <dl
      v-if="metadataItems.length"
      class="impact-subscore-explanation__list impact-subscore-explanation__list--metadata"
    >
      <div
        v-for="item in metadataItems"
        :key="item.label"
        class="impact-subscore-explanation__row"
      >
        <dt class="impact-subscore-explanation__term">{{ item.label }}</dt>
        <dd class="impact-subscore-explanation__value">{{ item.value }}</dd>
      </div>
    </dl>

    <dl
      v-if="mappingItems.length"
      class="impact-subscore-explanation__list impact-subscore-explanation__list--mapping"
    >
      <div
        v-for="item in mappingItems"
        :key="item.label"
        class="impact-subscore-explanation__row"
      >
        <dt class="impact-subscore-explanation__term">{{ item.label }}</dt>
        <dd class="impact-subscore-explanation__value">{{ item.value }}</dd>
      </div>
    </dl>

    <div v-if="rankingBadgeText" class="impact-subscore-explanation__ranking">
      <v-chip size="x-small" color="action-secondary" variant="tonal">
        {{ rankingBadgeText }}
      </v-chip>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, inject } from 'vue'
import { useI18n } from 'vue-i18n'
import { mdiCheckCircleOutline, mdiChartBellCurve } from '@mdi/js'
import { impactMethodologyHrefKey } from './impact-types'
import type { ScoreView } from './impact-types'
import { nameInSentence } from '~/utils/_name-in-sentence'
import {
  hasOptionalPlural,
  resolveOptionalPlural,
} from '~/utils/_optional-plural-unit'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const props = defineProps<{
  score: ScoreView
  absoluteValue: string | null
  productName: string
  productBrand: string
  productModel: string
  verticalTitle: string
  importanceDescription?: string | null
}>()

const { n, t, te, locale } = useI18n()

const normalizedScoreKey = computed(() => {
  const raw = props.score.id ?? ''
  const normalized = raw
    .toString()
    .trim()
    .toLowerCase()
    .replace(/[\s-]+/g, '_')
    .replace(/[^a-z0-9_]+/g, '')
    .replace(/^_+|_+$/g, '')

  return normalized.length ? normalized : 'default'
})

const translationBaseKey = computed(
  () => `product.impact.subscores.${normalizedScoreKey.value}`
)
const translationFallbackBase = 'product.impact.subscores.default'

const impactBetterIsLower = computed(
  () => (props.score.impactBetterIs ?? null) === 'LOWER'
)
const userBetterIsLower = computed(
  () => (props.score.userBetterIs ?? null) === 'LOWER'
)

const resolveTranslation = (
  suffix: string,
  params: Record<string, unknown>
) => {
  const candidate = `${translationBaseKey.value}.${suffix}`
  if (te(candidate)) {
    return t(candidate, params)
  }

  return t(`${translationFallbackBase}.${suffix}`, params)
}

const readIndicatorOrientationKey = computed(() =>
  impactBetterIsLower.value ? 'lower' : 'higher'
)

const resolveReadIndicatorTranslation = (
  suffix: string,
  params: Record<string, unknown>
) => {
  const orientedKey = `${translationBaseKey.value}.readIndicator.${readIndicatorOrientationKey.value}.${suffix}`
  if (te(orientedKey)) {
    return t(orientedKey, params)
  }

  const fallbackOrientedKey = `${translationFallbackBase}.readIndicator.${readIndicatorOrientationKey.value}.${suffix}`
  if (te(fallbackOrientedKey)) {
    return t(fallbackOrientedKey, params)
  }

  return resolveTranslation(`readIndicator.${suffix}`, params)
}

const normalizedVerticalTitle = computed(() =>
  nameInSentence(props.verticalTitle?.trim() ?? '', locale.value)
)

const productDisplayName = computed(() => {
  const brand = props.productBrand?.trim()
  const model = props.productModel?.trim()
  const segments = [brand, model].filter(segment => segment?.length)
  if (segments.length) {
    return segments.join(' ')
  }

  return props.productName
})

const absoluteStats = computed(() => props.score.absolute ?? null)

const importanceDescription = computed(() => {
  const scoreDescription =
    props.score.importanceDescription?.toString().trim() ?? ''
  const explicitDescription =
    props.importanceDescription?.toString().trim() ?? ''

  return explicitDescription || scoreDescription
})

const importanceTitle = computed(() =>
  t('product.impact.importanceTitle', {
    scoreName: props.score.label ?? '',
  })
)

const hasImportance = computed(() => importanceDescription.value.length > 0)

const scoreLabelLower = computed(() =>
  nameInSentence(props.score.label ?? '', locale.value)
)

const formatNumber = (
  value: number | null | undefined,
  options?: Intl.NumberFormatOptions
) => {
  if (typeof value !== 'number' || Number.isNaN(value)) {
    return null
  }

  return n(value, {
    maximumFractionDigits: 2,
    minimumFractionDigits: 0,
    ...options,
  })
}

const unitBase = computed(() => props.score.unit?.toString().trim() ?? '')
// A unit written as a word ("Jahr(e)") agrees with its number and is separated from it.
const unitIsWord = computed(() => hasOptionalPlural(unitBase.value))
const unitPluralRules = computed(() => new Intl.PluralRules(locale.value))

const resolveUnitLabel = (value: number | null | undefined): string => {
  const unit = unitBase.value
  if (!unit.length) {
    return ''
  }

  if (typeof value !== 'number' || Number.isNaN(value)) {
    return unit
  }

  const unitLower = unit.toLocaleLowerCase(locale.value)
  const pluralForm = unitPluralRules.value.select(Math.abs(value))

  if (unitLower === 'an' || unitLower === 'ans' || unitLower === 'an(s)') {
    return pluralForm === 'one' ? 'An' : 'Ans'
  }

  return resolveOptionalPlural(unit, value, locale.value)
}

const formatValueWithUnit = (
  value: string | null,
  rawValue: number | null | undefined
) => {
  if (!value) {
    return null
  }

  const unitLabel = resolveUnitLabel(rawValue)
  if (!unitLabel) {
    return value
  }

  const unitLower = unitLabel.toLocaleLowerCase(locale.value)
  const needsSpace =
    unitLower === 'an' || unitLower === 'ans' || unitIsWord.value
  return needsSpace ? `${value} ${unitLabel}` : `${value}${unitLabel}`
}

/**
 * Number of a text that writes the unit itself, right after it ("{sigma}{unit}"). A word unit cannot agree
 * there: the number carries it, and the `unit` parameter is empty.
 */
const formatValueBeforeUnit = (
  value: string | null,
  rawValue: number | null | undefined
) => (unitIsWord.value ? formatValueWithUnit(value, rawValue) : value)

const infoItems = computed(() => {
  const items: Array<{ label: string; value: string }> = []

  return items
})

const metadataItems = computed(() => {
  const entries = Object.entries(props.score.metadatas ?? {})
    .map(([key, value]) => ({ key, value }))
    .filter(
      entry => entry.value != null && String(entry.value).trim().length > 0
    )

  return entries.map(({ key, value }) => ({
    label: formatMetadataLabel(key),
    value: String(value),
  }))
})

const mappingItems = computed(() => {
  const mapping = props.score.numericMapping
  if (!mapping) {
    return []
  }

  return Object.entries(mapping)
    .sort(([, a], [, b]) => b - a)
    .map(([label, value]) => ({
      label,
      value: formatNumber(value) ?? '',
    }))
})

// The backend ranks real values only, in ascending order (0 = lowest score),
// against absolute.count. Displayed as a position where 1 is the best product.
// Imputed (virtual) criteria are not ranked.
const rankingValue = computed(() => {
  if (props.score.virtual || props.score.ranking == null) {
    return null
  }
  const ranking = Number(props.score.ranking)
  const count = Number(props.score.absolute?.count)
  if (!Number.isFinite(ranking) || !Number.isFinite(count)) {
    return null
  }
  const position = count - ranking
  if (position < 1 || position > count) {
    return null
  }

  return n(position, { maximumFractionDigits: 0, minimumFractionDigits: 0 })
})

const populationValue = computed(() => {
  const count = absoluteStats.value?.count
  if (typeof count !== 'number' || Number.isNaN(count)) {
    return null
  }

  return {
    raw: count,
    formatted: n(count, { maximumFractionDigits: 0, minimumFractionDigits: 0 }),
  }
})

const worstRawValue = computed(() =>
  impactBetterIsLower.value
    ? absoluteStats.value?.max
    : absoluteStats.value?.min
)
const bestRawValue = computed(() =>
  impactBetterIsLower.value
    ? absoluteStats.value?.min
    : absoluteStats.value?.max
)

const worstValue = computed(() => formatNumber(worstRawValue.value))

const bestValue = computed(() => formatNumber(bestRawValue.value))
const averageValue = computed(() => formatNumber(absoluteStats.value?.avg))
const worstValueWithUnit = computed(() =>
  formatValueWithUnit(worstValue.value, worstRawValue.value)
)
const bestValueWithUnit = computed(() =>
  formatValueWithUnit(bestValue.value, bestRawValue.value)
)
const averageValueWithUnit = computed(() =>
  formatValueWithUnit(averageValue.value, absoluteStats.value?.avg ?? null)
)

const normalizationMethod = computed(
  () => props.score.scoring?.normalization?.method ?? 'SIGMA'
)
const normalizationParams = computed(
  () => props.score.scoring?.normalization?.params ?? null
)
const scaleMin = computed(() => props.score.scoring?.scale?.min ?? 0)
const scaleMax = computed(() => props.score.scoring?.scale?.max ?? 5)

const averageOn20Value = computed(() => {
  if (normalizationMethod.value !== 'SIGMA') {
    return null
  }
  return formatNumber(10, { maximumFractionDigits: 0 })
})

const sigmaKValue = computed(() => normalizationParams.value?.sigmaK ?? 2)
const resolveSigmaBound = (direction: 1 | -1) => {
  const { avg, stdDev } = absoluteStats.value ?? {}
  if (!avg || stdDev == null) {
    return null
  }
  const bound = avg + direction * sigmaKValue.value * stdDev
  return formatValueBeforeUnit(formatNumber(bound), bound)
}
const sigmaLowerBound = computed(() => resolveSigmaBound(-1))
const sigmaUpperBound = computed(() => resolveSigmaBound(1))
const percentileValue = computed(() => {
  if (normalizationMethod.value !== 'PERCENTILE') {
    return null
  }
  if (typeof props.score.relativeValue !== 'number') {
    return null
  }
  return formatNumber((props.score.relativeValue / 5) * 100, {
    maximumFractionDigits: 0,
  })
})
const fixedMinValue = computed(() =>
  formatNumber(normalizationParams.value?.fixedMin ?? null)
)
const fixedMaxValue = computed(() =>
  formatNumber(normalizationParams.value?.fixedMax ?? null)
)
const quantileLowValue = computed(() =>
  formatNumber(normalizationParams.value?.quantileLow ?? null)
)
const quantileHighValue = computed(() =>
  formatNumber(normalizationParams.value?.quantileHigh ?? null)
)
const thresholdValue = computed(() =>
  formatNumber(normalizationParams.value?.threshold ?? null)
)
const constantValue = computed(() =>
  formatNumber(normalizationParams.value?.constantValue ?? null)
)
const fixedMinValueWithUnit = computed(() =>
  formatValueWithUnit(fixedMinValue.value, normalizationParams.value?.fixedMin)
)
const fixedMaxValueWithUnit = computed(() =>
  formatValueWithUnit(fixedMaxValue.value, normalizationParams.value?.fixedMax)
)
const quantileLowValueWithUnit = computed(() =>
  formatValueWithUnit(
    quantileLowValue.value,
    normalizationParams.value?.quantileLow
  )
)
const quantileHighValueWithUnit = computed(() =>
  formatValueWithUnit(
    quantileHighValue.value,
    normalizationParams.value?.quantileHigh
  )
)
const thresholdValueWithUnit = computed(() =>
  formatValueWithUnit(
    thresholdValue.value,
    normalizationParams.value?.threshold
  )
)
const constantValueWithUnit = computed(() =>
  formatValueWithUnit(
    constantValue.value,
    normalizationParams.value?.constantValue
  )
)
const mappingCount = computed(() => {
  const mapping = normalizationParams.value?.mapping
  if (!mapping) {
    return null
  }
  return Object.keys(mapping).length
})
const binaryUsesGreater = computed(
  () => normalizationParams.value?.greaterIsPass ?? true
)

const productAbsoluteValue = computed(() => {
  const rawValue = [
    absoluteStats.value?.value,
    props.score.value,
    props.score.absoluteValue,
  ].find(
    (value): value is number =>
      typeof value === 'number' && Number.isFinite(value)
  )

  if (rawValue != null) {
    return formatValueBeforeUnit(formatNumber(rawValue), rawValue)
  }

  return typeof props.absoluteValue === 'string' ? props.absoluteValue : null
})

const productOn20Value = computed(() => {
  if (typeof props.score.on20 !== 'number' || Number.isNaN(props.score.on20)) {
    return null
  }

  return formatNumber(props.score.on20, { maximumFractionDigits: 1 })
})

const readIndicatorParams = computed(() => ({
  scoreLabel: props.score.label,
  scoreLabelLower: scoreLabelLower.value,
  verticalTitle: normalizedVerticalTitle.value,
  worst: formatValueBeforeUnit(worstValue.value, worstRawValue.value),
  best: formatValueBeforeUnit(bestValue.value, bestRawValue.value),
  average: averageValue.value,
  worstValue: worstValueWithUnit.value,
  bestValue: bestValueWithUnit.value,
  averageValue: averageValueWithUnit.value,
  averageOn20: averageOn20Value.value,
  productName: productDisplayName.value,
  productAbsolute: productAbsoluteValue.value,
  productOn20: productOn20Value.value,
  count: populationValue.value?.formatted,
  ranking: rankingValue.value,
  unit: unitIsWord.value ? '' : (props.score.unit ?? ''),
  sigma: formatValueBeforeUnit(
    formatNumber(absoluteStats.value?.stdDev),
    absoluteStats.value?.stdDev
  ),
  sigmaK: formatNumber(sigmaKValue.value, { maximumFractionDigits: 1 }),
  sigmaLower: sigmaLowerBound.value,
  sigmaUpper: sigmaUpperBound.value,
  percentile: percentileValue.value,
  scaleMin: formatNumber(scaleMin.value),
  scaleMax: formatNumber(scaleMax.value),
  fixedMin: formatValueBeforeUnit(
    fixedMinValue.value,
    normalizationParams.value?.fixedMin
  ),
  fixedMax: formatValueBeforeUnit(
    fixedMaxValue.value,
    normalizationParams.value?.fixedMax
  ),
  fixedMinValue: fixedMinValueWithUnit.value,
  fixedMaxValue: fixedMaxValueWithUnit.value,
  quantileLow: formatValueBeforeUnit(
    quantileLowValue.value,
    normalizationParams.value?.quantileLow
  ),
  quantileHigh: formatValueBeforeUnit(
    quantileHighValue.value,
    normalizationParams.value?.quantileHigh
  ),
  quantileLowValue: quantileLowValueWithUnit.value,
  quantileHighValue: quantileHighValueWithUnit.value,
  threshold: formatValueBeforeUnit(
    thresholdValue.value,
    normalizationParams.value?.threshold
  ),
  thresholdValue: thresholdValueWithUnit.value,
  constantValue: constantValue.value,
  constantValueLabel: constantValueWithUnit.value,
  mappingCount: mappingCount.value,
  userBetterIs: userBetterIsLower.value ? 'lower' : 'higher',
}))

const rankingBadgeText = computed(() => {
  if (!rankingValue.value) {
    return null
  }

  if (populationValue.value?.formatted) {
    return t('product.impact.rankingBadge', {
      ranking: rankingValue.value,
      count: populationValue.value.formatted,
    })
  }

  return t('product.impact.rankingBadgeSingle', {
    ranking: rankingValue.value,
  })
})

const readIndicatorTitle = computed(() =>
  resolveTranslation('readIndicator.title', readIndicatorParams.value)
)

const hasEducationalPanels = computed(
  () => hasReadIndicatorContent.value || statisticalMethodItems.value.length > 0
)

const injectedMethodologyHref = inject(impactMethodologyHrefKey, null)
const methodologyUrl = computed(
  () =>
    injectedMethodologyHref?.value ??
    resolveLocalizedRoutePath('impact-score', locale.value)
)

const readIndicatorHighlights = computed(() => {
  const items: Array<{ id: string; text: string }> = []
  const params = readIndicatorParams.value
  const methodKey = normalizationMethod.value?.toUpperCase() ?? 'SIGMA'
  const methodSpecificLine = (() => {
    if (methodKey === 'SIGMA') {
      if (averageValueWithUnit.value && populationValue.value) {
        return resolveReadIndicatorTranslation('average', params)
      }
      return null
    }

    if (methodKey === 'PERCENTILE') {
      if (percentileValue.value) {
        return resolveReadIndicatorTranslation('percentile', params)
      }
      return null
    }

    if (methodKey === 'MINMAX_OBSERVED') {
      if (worstValueWithUnit.value && bestValueWithUnit.value) {
        return resolveReadIndicatorTranslation('minmax_observed', params)
      }
      return null
    }

    if (methodKey === 'MINMAX_FIXED') {
      if (fixedMinValueWithUnit.value && fixedMaxValueWithUnit.value) {
        return resolveReadIndicatorTranslation('minmax_fixed', params)
      }
      return null
    }

    if (methodKey === 'MINMAX_QUANTILE') {
      if (quantileLowValueWithUnit.value && quantileHighValueWithUnit.value) {
        return resolveReadIndicatorTranslation('minmax_quantile', params)
      }
      return null
    }

    if (methodKey === 'FIXED_MAPPING') {
      if (mappingCount.value) {
        return resolveReadIndicatorTranslation('fixed_mapping', params)
      }
      return null
    }

    if (methodKey === 'BINARY') {
      if (thresholdValueWithUnit.value) {
        const binaryKey = binaryUsesGreater.value
          ? 'binary_greater'
          : 'binary_lower'
        return resolveReadIndicatorTranslation(binaryKey, params)
      }
      return null
    }

    if (methodKey === 'CONSTANT') {
      if (constantValueWithUnit.value) {
        return resolveReadIndicatorTranslation('constant', params)
      }
      return null
    }

    return null
  })()

  if (worstValue.value) {
    items.push({
      id: 'worst',
      text: resolveReadIndicatorTranslation('worst', params),
    })
  }

  if (bestValue.value && populationValue.value) {
    items.push({
      id: 'best',
      text: resolveReadIndicatorTranslation('best', params),
    })
  }

  if (methodSpecificLine) {
    items.push({
      id: `method-${methodKey.toLowerCase()}`,
      text: methodSpecificLine,
    })
  }

  return items.filter(item => item.text?.toString().trim().length)
})

const readIndicatorDetails = computed(() => {
  const paragraphs: string[] = []
  const params = readIndicatorParams.value

  if (productAbsoluteValue.value && productOn20Value.value) {
    paragraphs.push(resolveReadIndicatorTranslation('product', params))
  }

  return paragraphs.filter(paragraph => paragraph?.toString().trim().length)
})

const resolveStatisticalMethodTranslation = (
  suffix: string,
  params: Record<string, unknown>
) => {
  const candidate = `${translationBaseKey.value}.statisticalMethod.${suffix}`
  if (te(candidate)) {
    return t(candidate, params)
  }

  return t(`${translationFallbackBase}.statisticalMethod.${suffix}`, params)
}

const statisticalMethodTitle = computed(() => {
  const methodKey = normalizationMethod.value?.toLowerCase() ?? 'sigma'
  return resolveStatisticalMethodTranslation(
    `titles.${methodKey}`,
    readIndicatorParams.value
  )
})

const resolveStatisticalMethodInfoTranslation = (
  suffix: string,
  params: Record<string, unknown>
) => {
  const candidate = `${translationBaseKey.value}.statisticalMethodInfo.${suffix}`
  if (te(candidate)) {
    return t(candidate, params)
  }

  return t(`${translationFallbackBase}.statisticalMethodInfo.${suffix}`, params)
}

const statisticalMethodInfo = computed(() => {
  const params = readIndicatorParams.value
  const methodKey = normalizationMethod.value?.toLowerCase() ?? 'sigma'
  const methodKeyCandidate = `${translationBaseKey.value}.statisticalMethodInfo.${methodKey}`
  const fallbackKey = `${translationFallbackBase}.statisticalMethodInfo.${methodKey}`

  if (!te(methodKeyCandidate) && !te(fallbackKey)) {
    return null
  }

  return {
    title: resolveStatisticalMethodInfoTranslation('title', params),
    body: resolveStatisticalMethodInfoTranslation(methodKey, params),
  }
})

const statisticalMethodItems = computed(() => {
  const items: string[] = []
  const params = readIndicatorParams.value
  const methodKey = normalizationMethod.value?.toUpperCase() ?? 'SIGMA'

  if (methodKey === 'SIGMA') {
    if (sigmaLowerBound.value && sigmaUpperBound.value) {
      items.push(resolveStatisticalMethodTranslation('sigma.bounds', params))
    }
    if (sigmaKValue.value != null) {
      items.push(resolveStatisticalMethodTranslation('sigma.scoring', params))
    }
    if (absoluteStats.value?.stdDev != null) {
      items.push(
        resolveStatisticalMethodTranslation('sigma.distribution', params)
      )
    }
  } else if (methodKey === 'PERCENTILE') {
    items.push(
      resolveStatisticalMethodTranslation('percentile.scoring', params)
    )
    if (percentileValue.value) {
      items.push(
        resolveStatisticalMethodTranslation('percentile.value', params)
      )
    }
  } else if (methodKey === 'MINMAX_OBSERVED') {
    if (worstValue.value && bestValue.value) {
      items.push(
        resolveStatisticalMethodTranslation('minmax_observed.scoring', params)
      )
    }
  } else if (methodKey === 'MINMAX_FIXED') {
    if (props.score.numericMapping) {
      items.push(
        resolveStatisticalMethodTranslation('fixed_mapping.scoring', params)
      )
    } else if (fixedMinValue.value && fixedMaxValue.value) {
      items.push(
        resolveStatisticalMethodTranslation('minmax_fixed.scoring', params)
      )
    }
  } else if (methodKey === 'MINMAX_QUANTILE') {
    if (quantileLowValue.value && quantileHighValue.value) {
      items.push(
        resolveStatisticalMethodTranslation('minmax_quantile.scoring', params)
      )
    }
  } else if (methodKey === 'FIXED_MAPPING') {
    items.push(
      resolveStatisticalMethodTranslation('fixed_mapping.scoring', params)
    )
  } else if (methodKey === 'BINARY') {
    const binaryKey = binaryUsesGreater.value
      ? 'binary.scoring_greater'
      : 'binary.scoring_lower'
    items.push(resolveStatisticalMethodTranslation(binaryKey, params))
  } else if (methodKey === 'CONSTANT') {
    if (constantValue.value) {
      items.push(
        resolveStatisticalMethodTranslation('constant.scoring', params)
      )
    }
  }

  return items.filter(item => item?.toString().trim().length)
})

const hasReadIndicatorContent = computed(
  () =>
    readIndicatorHighlights.value.length > 0 ||
    readIndicatorDetails.value.length > 0 ||
    Boolean(props.score.description)
)

const hasContent = computed(
  () =>
    hasReadIndicatorContent.value ||
    statisticalMethodItems.value.length > 0 ||
    infoItems.value.length > 0 ||
    metadataItems.value.length > 0 ||
    mappingItems.value.length > 0 ||
    Boolean(rankingBadgeText.value) ||
    hasImportance.value
)

function formatMetadataLabel(rawKey: string): string {
  const humanized = rawKey
    .replace(/[_-]+/g, ' ')
    .replace(/([a-z])([A-Z])/g, '$1 $2')
    .replace(/\s+/g, ' ')
    .trim()

  return humanized
    .split(' ')
    .filter(Boolean)
    .map(part => part.charAt(0).toUpperCase() + part.slice(1))
    .join(' ')
}
</script>

<style scoped>
.impact-subscore-explanation {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.impact-subscore-explanation__section {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.impact-subscore-explanation__title {
  margin: 0;
  font-size: 0.95rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.impact-subscore-explanation__bullet-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 0.5rem;
}

.impact-subscore-explanation__bullet-item {
  display: flex;
  align-items: flex-start;
  gap: 0.5rem;
  font-size: 0.9rem;
  color: rgba(var(--v-theme-text-secondary), 0.95);
  line-height: 1.6;
}

.impact-subscore-explanation__bullet-icon {
  color: rgba(var(--v-theme-text-accent), 0.9);
}

.impact-subscore-explanation__paragraph {
  margin: 0;
  font-size: 0.9rem;
  color: rgba(var(--v-theme-text-secondary), 0.95);
  line-height: 1.6;
}

.impact-subscore-explanation__description {
  margin: 0;
  font-size: 0.9rem;
  color: rgba(var(--v-theme-text-secondary), 0.85);
}

.impact-subscore-explanation__info-card {
  padding: 0.75rem 1rem;
  border-radius: 16px;
  background: rgba(var(--v-theme-surface-primary-050), 0.9);
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.08);
}

.impact-subscore-explanation__info-card-content {
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
}

.impact-subscore-explanation__info-title {
  margin: 0;
  font-size: 0.85rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.impact-subscore-explanation__info-body {
  margin: 0;
  font-size: 0.85rem;
  color: rgba(var(--v-theme-text-secondary), 0.95);
  line-height: 1.5;
}

.impact-subscore-explanation__list {
  margin: 0;
  display: grid;
  gap: 0.5rem;
}

.impact-subscore-explanation__list--metadata {
  border-top: 1px solid rgba(var(--v-theme-border-primary-strong), 0.12);
  padding-top: 0.75rem;
}

.impact-subscore-explanation__row {
  display: flex;
  justify-content: space-between;
  gap: 1rem;
}

.impact-subscore-explanation__term {
  margin: 0;
  font-size: 0.85rem;
  color: rgba(var(--v-theme-text-secondary), 0.85);
}

.impact-subscore-explanation__value {
  margin: 0;
  font-size: 0.9rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.impact-subscore-explanation__ranking {
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 640px) {
  .impact-subscore-explanation__row {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
