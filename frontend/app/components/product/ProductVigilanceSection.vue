<template>
  <section class="product-vigilance">
    <ProductSectionHeader
      :title="t('product.vigilance.title')"
      :subtitle-html="sanitize(t('product.vigilance.subtitle'))"
    />

    <v-row justify="center">
      <!-- End of Life Card -->
      <v-col v-if="isEndOfLife" cols="12" :md="cardColumnSize">
        <v-card
          class="product-vigilance__card product-vigilance__card--eol h-100"
          color="warning"
          variant="tonal"
        >
          <v-card-text class="product-vigilance__card-body">
            <div class="product-vigilance__card-layout">
              <v-icon
                class="product-vigilance__card-icon"
                size="40"
                :icon="mdiAlertDecagramOutline"
              />
              <div class="product-vigilance__card-content">
                <p class="product-vigilance__card-title">
                  {{ t('product.impact.endOfLifeTitle') }}
                </p>
                <!-- eslint-disable vue/no-v-html -->
                <p
                  class="product-vigilance__card-description"
                  v-html="sanitize(endOfLifeDescription)"
                />
                <!-- eslint-enable vue/no-v-html -->
              </div>
            </div>
          </v-card-text>
        </v-card>
      </v-col>

      <!-- Conflicting Attributes Card -->
      <v-col v-if="hasConflictingAttributes" cols="12" :md="cardColumnSize">
        <v-card
          class="product-vigilance__card product-vigilance__card--conflicts h-100"
          color="error"
          variant="tonal"
        >
          <v-card-text class="product-vigilance__card-body">
            <div class="product-vigilance__card-layout">
              <v-icon
                class="product-vigilance__card-icon"
                size="40"
                :icon="mdiAlertCircleOutline"
              />
              <div class="product-vigilance__card-content">
                <p class="product-vigilance__card-title">
                  {{ t('product.vigilance.conflicts.title') }}
                </p>
                <!-- eslint-disable vue/no-v-html -->
                <p
                  class="product-vigilance__card-description"
                  v-html="
                    sanitize(t('product.vigilance.conflicts.description'))
                  "
                />
                <!-- eslint-enable vue/no-v-html -->

                <div class="product-vigilance__conflicts-list">
                  <div
                    v-for="attr in displayedConflictingAttributes"
                    :key="attr.name"
                    class="product-vigilance__conflict-item"
                  >
                    <ProductAttributeSourcingLabel
                      :sourcing="attr.sourcing"
                      :value="attr.sourcing?.bestValue ?? attr.value ?? ''"
                      :enable-tooltip="true"
                    >
                      {{ resolveAttributeLabel(attr) }}
                    </ProductAttributeSourcingLabel>
                  </div>
                </div>

                <v-btn
                  v-if="conflictingAttributes.length > 10"
                  variant="text"
                  density="compact"
                  class="mt-2 px-0 text-lowercase ml-n2"
                  :prepend-icon="
                    showAllConflicts ? mdiChevronUp : mdiChevronDown
                  "
                  @click="showAllConflicts = !showAllConflicts"
                >
                  {{
                    showAllConflicts
                      ? t('product.vigilance.conflicts.showLess')
                      : t('product.vigilance.conflicts.showMore')
                  }}
                </v-btn>
              </div>
            </div>
          </v-card-text>
        </v-card>
      </v-col>

      <!-- Data Quality Card -->
      <v-col v-if="isLowDataQuality" cols="12" :md="cardColumnSize">
        <v-card
          class="product-vigilance__card product-vigilance__card--quality h-100"
          color="warning"
          variant="tonal"
        >
          <v-card-text class="product-vigilance__card-body">
            <div class="product-vigilance__card-layout">
              <v-icon
                class="product-vigilance__card-icon"
                size="40"
                :icon="mdiDatabaseAlertOutline"
              />
              <div class="product-vigilance__card-content">
                <p class="product-vigilance__card-title">
                  {{ t('product.vigilance.quality.title') }}
                </p>
                <!-- eslint-disable vue/no-v-html -->
                <p
                  class="product-vigilance__card-description"
                  v-html="
                    sanitize(
                      t('product.vigilance.quality.description', {
                        score: dataQualityScoreValue,
                        avg: dataQualityAvg,
                      })
                    )
                  "
                />
                <!-- eslint-enable vue/no-v-html -->
              </div>
            </div>
          </v-card-text>
        </v-card>
      </v-col>

      <!-- Competition Vigilance Card -->
      <v-col v-if="isLowCompetition" cols="12" :md="cardColumnSize">
        <v-card
          class="product-vigilance__card product-vigilance__card--competition h-100"
          color="warning"
          variant="tonal"
        >
          <v-card-text class="product-vigilance__card-body">
            <div class="product-vigilance__card-layout">
              <v-icon
                class="product-vigilance__card-icon"
                size="40"
                :icon="mdiAlertOutline"
              />
              <div class="product-vigilance__card-content">
                <p class="product-vigilance__card-title">
                  {{ t('product.price.competition.title') }}
                </p>
                <!-- eslint-disable vue/no-v-html -->
                <p
                  class="product-vigilance__card-description"
                  v-html="
                    sanitize(t('product.price.competition.lowDescription'))
                  "
                />
                <!-- eslint-enable vue/no-v-html -->
                <v-btn
                  class="mt-2 align-self-start"
                  size="small"
                  color="warning"
                  variant="outlined"
                  :prepend-icon="mdiEyeOutline"
                  @click="emit('click:offers')"
                >
                  {{
                    t('product.price.competition.cta', {
                      count: competitionCount + 0,
                    })
                  }}
                </v-btn>
              </div>
            </div>
          </v-card-text>
        </v-card>
      </v-col>

      <!-- Similar Model Card: half a row, out of `activeCardCount`, so that the other cards keep their width. -->
      <v-col v-if="nearModel" cols="12" md="6">
        <v-card
          class="product-vigilance__card product-vigilance__card--near-model h-100"
          color="info"
          variant="tonal"
        >
          <v-card-text class="product-vigilance__card-body">
            <div class="product-vigilance__card-layout">
              <v-icon
                class="product-vigilance__card-icon"
                size="40"
                :icon="mdiApproximatelyEqual"
              />
              <div class="product-vigilance__card-content">
                <p class="product-vigilance__card-title">
                  {{ t('product.vigilance.nearModel.title') }}
                </p>
                <!-- Names and merchant titles: interpolated text only, never v-html. -->
                <p
                  v-for="(line, index) in nearModelLines"
                  :key="index"
                  class="product-vigilance__card-description"
                >
                  {{ line }}
                </p>
                <p class="product-vigilance__card-description">
                  <template v-if="nearModel.name">
                    {{ t('product.vigilance.nearModel.linkLabel') + ' ' }}
                  </template>
                  <NuxtLink
                    :to="nearModel.path"
                    class="product-vigilance__near-model-link"
                  >
                    {{
                      nearModel.name ??
                      t('product.vigilance.nearModel.linkFallback')
                    }}
                  </NuxtLink>
                </p>
              </div>
            </div>
          </v-card-text>
        </v-card>
      </v-col>
    </v-row>
  </section>
</template>

<script setup lang="ts">
import {
  mdiAlertCircleOutline,
  mdiAlertDecagramOutline,
  mdiAlertOutline,
  mdiApproximatelyEqual,
  mdiChevronDown,
  mdiChevronUp,
  mdiDatabaseAlertOutline,
  mdiEyeOutline,
} from '@mdi/js'
import { computed, toRef, ref } from 'vue'
import type { PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import { formatLocalizedDay } from '~~/shared/utils/localized-day'
import DOMPurify from 'isomorphic-dompurify'
import { normalizeTimestamp } from '~/utils/date-parsing'
import { capitalizeFirstLetter } from '~/utils/_product-title'
import { collectConflictingAttributes } from '~/utils/_product-conflicts'
import { resolveNearModelNotice } from '~/utils/_near-model'
import type {
  AttributeConfigDto,
  ProductAttributeDto,
  ProductDto,
} from '~~/shared/api-client'

const props = defineProps({
  sectionId: {
    type: String,
    default: 'vigilance',
  },
  product: {
    type: Object as PropType<ProductDto>,
    required: true,
  },
  attributeConfigs: {
    type: Array as PropType<AttributeConfigDto[]>,
    default: () => [],
  },
  onMarketEndDate: {
    type: [String, Number, Date] as PropType<
      string | number | Date | null | undefined
    >,
    default: null,
  },
})

const { t, n, locale } = useI18n()
const product = toRef(props, 'product')

const attributeConfigNameByKey = computed(() => {
  return props.attributeConfigs.reduce<Map<string, string>>((map, config) => {
    const key = config.key?.trim().toLowerCase()
    const name = config.name?.trim()

    if (key && name) {
      map.set(key, name)
    }

    return map
  }, new Map<string, string>())
})

// --- End of Life Logic ---
const supportStartDate = computed<Date | null>(() => {
  const normalized = normalizeTimestamp(props.onMarketEndDate)
  if (!normalized) return null
  const date = new Date(normalized)
  if (isNaN(date.getTime())) return null
  return date
})

const isEndOfLife = computed(() => {
  if (!supportStartDate.value) return false
  return supportStartDate.value < new Date()
})

const formattedSupportStartDate = computed(() => {
  if (!supportStartDate.value) return ''
  return formatLocalizedDay(supportStartDate.value, locale.value, {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  })
})

const productBrand = computed(() => product.value.identity?.brand ?? '')

/**
 * Support the brand guarantees once the product is no longer sold, in years (EPREL). The timeline of front-api
 * counts it from the same date (`EPREL_SUPPORT_END`). Spare parts and software updates have their own attributes.
 */
const GUARANTEED_SUPPORT_KEY = 'MINGUARANTEEDSUPPORTYEARS'

const legalSupportDuration = computed(() => {
  const attribute =
    product.value.attributes?.indexedAttributes?.[GUARANTEED_SUPPORT_KEY]
  const years = Number(attribute?.numericValue ?? attribute?.value)
  return years > 0 ? t('common.count.years', { count: years }, years) : null
})

const endOfLifeDescription = computed(() => {
  const brand = productBrand.value
  const onMarketEndDate = formattedSupportStartDate.value
  if (!onMarketEndDate) {
    return t('product.impact.endOfLifeDescriptionFallback', { brand })
  }
  if (!legalSupportDuration.value) {
    return t('product.impact.endOfLifeDescriptionWithoutSupport', {
      brand,
      onMarketEndDate,
    })
  }
  return t('product.impact.endOfLifeDescription', {
    brand,
    onMarketEndDate,
    legalSupportDuration: legalSupportDuration.value,
  })
})

// --- Conflicting Attributes Logic ---
const conflictingAttributes = computed(() =>
  collectConflictingAttributes(product.value)
)

// Matches raw enum-style attribute keys such as "COLOUR" or "NOISE_LEVEL"
// that sometimes leak through as-is, whether from a missing config entry or
// a config/attribute name field that was itself never given a proper label.
const RAW_ATTRIBUTE_KEY_PATTERN = /^[A-Z0-9]+(_[A-Z0-9]+)*$/

const humanizeRawKey = (key: string) =>
  capitalizeFirstLetter(key.toLowerCase().replaceAll('_', ' '))

const resolveAttributeLabel = (
  attribute: ProductAttributeDto | null | undefined
) => {
  if (!attribute) {
    return ''
  }

  // The DTO `name` carries the attribute key (e.g. `screen_size`).
  const name = attribute.name?.trim()
  const configuredName = name
    ? attributeConfigNameByKey.value.get(name.toLowerCase())
    : undefined
  const label = configuredName || name || ''

  if (label && RAW_ATTRIBUTE_KEY_PATTERN.test(label)) {
    return humanizeRawKey(label)
  }

  return label
}

const hasConflictingAttributes = computed(
  () => conflictingAttributes.value.length > 0
)

const showAllConflicts = ref(false)

const emit = defineEmits<{
  (e: 'click:offers'): void
}>()

const displayedConflictingAttributes = computed(() => {
  if (showAllConflicts.value) {
    return conflictingAttributes.value
  }
  return conflictingAttributes.value.slice(0, 10)
})

// --- Data Quality Logic ---
const dataQualityScore = computed(
  () => product.value.scores?.scores?.['DATA_QUALITY']
)

const dataQualityScoreValueNum = computed(() => {
  return (dataQualityScore.value?.value ?? 0) * 4
})

// Locale decimal separator ("8,0" in French), one decimal.
const formatOn20 = (value: number) =>
  n(value, { minimumFractionDigits: 1, maximumFractionDigits: 1 })

const dataQualityScoreValue = computed(() => {
  // Convert 0-5 scale to 0-20
  return formatOn20(dataQualityScoreValueNum.value)
})

const dataQualityAvgNum = computed(() => {
  return (
    (dataQualityScore.value?.relativ?.avg ??
      dataQualityScore.value?.absolute?.avg ??
      0) * 4
  )
})

const dataQualityAvg = computed(() => {
  // Convert 0-5 scale to 0-20
  return formatOn20(dataQualityAvgNum.value)
})

const isLowDataQuality = computed(() => {
  if (!dataQualityScore.value) return false
  // Alert if score is strictly lower than average
  return dataQualityScoreValueNum.value < dataQualityAvgNum.value
})

// --- Competition Vigilance Logic ---
const allOffers = computed(() => {
  const byCondition = product.value.offers?.offersByCondition ?? {}
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const list: any[] = []

  for (const [condition, offers] of Object.entries(byCondition)) {
    if (Array.isArray(offers)) {
      offers.forEach(offer => {
        list.push({ ...offer, condition })
      })
    }
  }

  return list
})

const isLowCompetition = computed(() => {
  const count = allOffers.value.length
  return count > 0 && count <= 2
})

const competitionCount = computed(() => allOffers.value.length)

// --- Similar Model Logic (GOU-5754) ---
const nearModel = computed(() => resolveNearModelNotice(product.value))

const nearModelLines = computed<string[]>(() => {
  const statement = nearModel.value?.statement
  switch (statement?.kind) {
    case 'unproven':
      return [t('product.vigilance.nearModel.unproven')]
    case 'different':
      return [t('product.vigilance.nearModel.different')]
    case 'separate':
      return [t('product.vigilance.nearModel.separate')]
    case 'measure':
    case 'label': {
      const { name, value, otherValue } = statement
      const values = { name, value, otherValue }
      return [
        t('product.vigilance.nearModel.different'),
        statement.kind === 'measure'
          ? t('product.vigilance.nearModel.measure', values)
          : t('product.vigilance.nearModel.label', values),
      ]
    }
    case 'bundle': {
      const { titles } = statement
      return [
        t('product.vigilance.nearModel.bundle'),
        ...(titles
          ? [
              t('product.vigilance.nearModel.titleHere', {
                title: titles.here,
              }),
              t('product.vigilance.nearModel.titleOther', {
                title: titles.other,
              }),
            ]
          : []),
      ]
    }
    default:
      return []
  }
})

// --- Active Cards & Layout Logic ---
const activeCardCount = computed(() => {
  let count = 0
  if (isEndOfLife.value) count++
  if (hasConflictingAttributes.value) count++
  if (isLowDataQuality.value) count++
  if (isLowCompetition.value) count++
  return count
})

const cardColumnSize = computed(() => {
  const count = activeCardCount.value
  if (count <= 2) return 6
  if (count === 3) return 4
  return 3
})
function sanitize(content: string | null | undefined): string {
  if (!content) return ''
  return DOMPurify.sanitize(content, {
    ADD_ATTR: ['target', 'rel', 'class'],
  })
}
</script>

<style scoped>
.product-vigilance {
  display: flex;
  flex-direction: column;
  gap: 1.5rem;
}

.product-vigilance__card {
  border-radius: 16px;
  overflow: hidden;
}

.product-vigilance__card-body {
  padding: 1.5rem;
}

.product-vigilance__card-layout {
  display: flex;
  align-items: flex-start;
  gap: 1.5rem;
}

.product-vigilance__card-icon {
  flex-shrink: 0;
}

.product-vigilance__card--eol .product-vigilance__card-icon {
  color: rgb(var(--v-theme-state-warning-text));
}

.product-vigilance__card--conflicts .product-vigilance__card-icon {
  color: rgb(var(--v-theme-state-error-text));
}

.product-vigilance__card--quality .product-vigilance__card-icon {
  color: rgb(var(--v-theme-state-warning-text));
}

.product-vigilance__card--near-model .product-vigilance__card-icon {
  color: rgb(var(--v-theme-state-info-text));
}

/* A long reference wraps inside the card, which hides what overflows. */
.product-vigilance__card--near-model .product-vigilance__card-content {
  min-width: 0;
  overflow-wrap: anywhere;
}

.product-vigilance__near-model-link {
  display: inline-block;
  min-height: 24px;
  color: rgb(var(--v-theme-text-link));
  text-decoration: underline;
}

.product-vigilance__card-content {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  flex-grow: 1;
}

.product-vigilance__card-title {
  font-size: 1.1em;
  font-weight: 700;
  margin: 0;
  color: rgba(var(--v-theme-text-primary), 0.95);
}

.product-vigilance__card-description {
  margin: 0;
  color: rgba(var(--v-theme-text-secondary), 0.9);
  line-height: 1.5;
}

.product-vigilance__conflicts-list {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  margin-top: 1rem;
}

.product-vigilance__conflict-item {
  font-size: 0.95rem;
  color: rgba(var(--v-theme-text-primary), 0.95);
}
</style>
