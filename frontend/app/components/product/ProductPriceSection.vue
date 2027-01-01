<template>
  <section class="product-price">
    <ProductSectionHeader :title="$t('product.price.title')" />

    <div class="product-price__content">
      <ProductPriceVerdict :product="computedProduct" />

      <!-- Best Offers Section -->
      <div id="offers-list" class="product-price__section">
        <h3 v-if="allOffers.length > 1" class="product-price__subtitle-h3">
          {{ offersTitle }}
        </h3>
        <v-alert
          v-if="showNoOffersBanner"
          type="info"
          variant="tonal"
          class="product-price__no-offers"
        >
          {{ $t('product.price.noOffersBanner') }}
        </v-alert>
        <ProductAmazonSearchLink
          v-if="showNoOffersBanner && showAmazonSearchLink && amazonSearchLink"
          :link="amazonSearchLink"
          :gtin="productGtin"
          placement="price-section-amazon-search"
          class="product-price__amazon-search"
        />

        <v-row align="center" justify="center">
          <v-col cols="12" md="8">
            <!-- Offers Table -->
            <v-data-table
              v-if="allOffers.length > 1"
              :headers="offersHeaders"
              :items="allOffers"
              class="rounded-xl border product-price__offers-table"
              density="comfortable"
              :items-per-page="5"
              :hide-default-footer="allOffers.length <= 5"
              hover
              @click:row="onRowClick"
            >
              <template #[`item.merchant`]="{ item }">
                <div class="d-flex align-center gap-2">
                  <img
                    v-if="item.favicon"
                    :src="item.favicon"
                    width="24"
                    height="24"
                    class="rounded"
                    :alt="item.datasourceName"
                  />
                  <div class="product-price__merchant">
                    <span class="font-weight-semibold">{{
                      item.datasourceName
                    }}</span>
                    <!-- The delivery has its own column. -->
                    <ProductOfferMentions
                      :offer="item"
                      :show-delivery="false"
                    />
                  </div>
                </div>
              </template>
              <template #[`item.price`]="{ item }">
                <span class="font-weight-bold">{{
                  formatCurrency(item.price, item.currency)
                }}</span>
              </template>
              <template #[`item.shipping`]="{ item }">
                <div
                  v-if="item.homeMarket"
                  class="product-price__foreign-merchant"
                >
                  <span>{{ $t('product.price.foreignMerchant.label') }}</span>
                  <v-btn
                    :aria-label="$t('product.price.foreignMerchant.hint')"
                    icon
                    variant="text"
                    size="x-small"
                  >
                    <v-icon :icon="mdiInformationOutline" size="small" />
                    <v-tooltip
                      activator="parent"
                      location="top"
                      max-width="320"
                      :text="$t('product.price.foreignMerchant.hint')"
                    />
                  </v-btn>
                </div>
                <div
                  v-else-if="
                    resolveShipping(item).cost || resolveShipping(item).delay
                  "
                  class="product-price__shipping"
                >
                  <div v-if="resolveShipping(item).cost">
                    {{ resolveShipping(item).cost }}
                  </div>
                  <div
                    v-if="resolveShipping(item).delay"
                    class="text-medium-emphasis"
                  >
                    {{ resolveShipping(item).delay }}
                  </div>
                </div>
              </template>
              <template #[`item.condition`]="{ item }">
                <v-chip
                  size="small"
                  :color="
                    item.condition === 'NEW'
                      ? NEW_CONDITION_COLOR
                      : OCCASION_CONDITION_COLOR
                  "
                  variant="tonal"
                  class="font-weight-semibold"
                  :class="{
                    'product-price__condition--occasion':
                      item.condition !== 'NEW',
                  }"
                >
                  {{
                    $t(
                      `product.price.condition.${item.condition}`,
                      item.condition
                    )
                  }}
                </v-chip>
              </template>
              <template #[`item.actions`]="{ item }">
                <ProductOfferReportLink
                  :gtin="productGtin"
                  :merchant="item.datasourceName"
                  icon
                />
                <v-btn
                  :href="resolveOfferLink(item) ?? undefined"
                  target="_blank"
                  :rel="AFFILIATE_LINK_REL"
                  :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
                  icon
                  variant="text"
                  size="small"
                  color="action-secondary"
                  @click="
                    handleOfferRedirectClick(
                      item,
                      'offers-table',
                      resolveOfferLink(item)
                    )
                  "
                >
                  <v-icon :icon="mdiOpenInNew" />
                </v-btn>
              </template>
            </v-data-table>
            <!-- A single offer has no table: its price is in the history block below. -->
            <PriceTaxNotice
              v-if="!showNoOffersBanner"
              class="product-price__tax-notice mt-3 mb-0"
            />
          </v-col>

          <v-col cols="12" md="4">
            <v-card
              v-if="allOffers.length > 2"
              class="product-price__competition-card"
              :class="`product-price__competition-card--${competitionLevel.tone}`"
              variant="flat"
            >
              <div class="product-price__competition-content">
                <div
                  class="product-price__competition-icon"
                  :class="`product-price__competition-icon--${competitionLevel.tone}`"
                >
                  <v-icon :icon="competitionLevel.icon" size="28" />
                </div>
                <div class="product-price__competition-text">
                  <p class="product-price__competition-eyebrow">
                    {{ $t('product.price.competition.title') }}
                  </p>
                  <h4 class="product-price__competition-title">
                    {{ $t(competitionLevel.labelKey) }}
                  </h4>
                  <p class="product-price__competition-subtitle">
                    {{ $t(competitionLevel.descriptionKey) }}
                  </p>
                </div>
                <v-chip
                  class="product-price__competition-count"
                  variant="tonal"
                  :color="competitionLevel.color"
                  size="small"
                >
                  {{
                    $t('product.price.competition.count', {
                      count: allOffers.length,
                    })
                  }}
                </v-chip>
              </div>
            </v-card>
          </v-col>
        </v-row>
      </div>

      <ProductVariantGrid
        v-if="product?.base?.variants"
        :product="product"
        class="product-price__section mt-10"
      />

      <!-- History Section -->
      <div class="product-price__section product-price__history-section mt-10">
        <h3 class="product-price__subtitle-h3 mb-4">
          {{ $t('product.price.history') }}
        </h3>

        <div
          id="price-history"
          class="product-price__charts"
          :class="{
            'product-price__charts--single': visibleChartsCount === 1,
            'product-price__charts--empty': visibleChartsCount === 0,
          }"
        >
          <article
            v-if="showNewSection"
            ref="newChartCardRef"
            class="product-price__chart-card"
          >
            <header class="product-price__chart-header">
              <div class="product-price__chart-heading">
                <h4>{{ $t('product.price.newOffers') }}</h4>
                <p v-if="newTrendLabel" class="product-price__trend">
                  {{ newTrendLabel }}
                </p>
              </div>
            </header>
            <v-row class="ma-0">
              <v-col cols="12" lg="4">
                <div class="product-price__metrics h-100 pa-4">
                  <!-- Best Offer CTA -->
                  <a
                    v-if="bestNewOffer && bestNewOfferLink"
                    :href="bestNewOfferLink"
                    target="_blank"
                    :rel="AFFILIATE_LINK_REL"
                    :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
                    class="product-price__history-cta"
                    @click="
                      handleOfferRedirectClick(
                        bestNewOffer,
                        'price-history-cta',
                        bestNewOfferLink
                      )
                    "
                  >
                    <img
                      v-if="bestNewOffer.favicon"
                      :src="bestNewOffer.favicon"
                      :alt="bestNewOffer.datasourceName ?? ''"
                      class="product-price__history-cta-icon"
                    />
                    <v-icon
                      v-else
                      :icon="mdiStore"
                      size="24"
                      class="product-price__history-cta-icon"
                    />
                    <div class="product-price__history-cta-info">
                      <span class="product-price__history-cta-price">
                        {{
                          formatCurrency(
                            bestNewOffer.price,
                            bestNewOffer.currency
                          )
                        }}
                      </span>
                      <span class="product-price__history-cta-merchant">
                        {{ bestNewOffer.datasourceName }}
                      </span>
                    </div>
                    <v-icon :icon="mdiOpenInNew" size="18" />
                  </a>
                  <ProductPriceEmptyCard
                    v-else
                    :icon="mdiTagOffOutline"
                    :label="$t('product.price.noOffers.new')"
                    :hint="lastKnownNewPriceLabel"
                  />
                  <div
                    v-if="bestNewOffer && bestNewOfferLink"
                    class="product-price__history-cta-mentions"
                  >
                    <ProductOfferMentions
                      :offer="bestNewOffer"
                      :best-among="
                        offersOfBucket(offers?.offersByCondition, 'new')
                      "
                    />
                    <ProductOfferReportLink
                      :gtin="productGtin"
                      :merchant="bestNewOffer.datasourceName"
                    />
                  </div>

                  <div v-if="newStats" class="product-price__metrics-summary">
                    <div class="product-price__metrics-list">
                      <div class="product-price__metrics-row">
                        <v-icon
                          :icon="mdiTrendingDown"
                          size="20"
                          class="product-price__metrics-stat-icon"
                          aria-hidden="true"
                        />
                        <div class="product-price__metrics-stat-text">
                          <span class="product-price__metrics-stat-label">{{
                            $t('product.price.metrics.lowest')
                          }}</span>
                          <span class="product-price__metrics-stat-value">
                            {{
                              formatStat(
                                newStats.min,
                                bestNewOffer?.currency ??
                                  props.offers?.bestPrice?.currency
                              )
                            }}
                          </span>
                        </div>
                      </div>
                      <div class="product-price__metrics-row">
                        <v-icon
                          :icon="mdiChartLine"
                          size="20"
                          class="product-price__metrics-stat-icon"
                          aria-hidden="true"
                        />
                        <div class="product-price__metrics-stat-text">
                          <span class="product-price__metrics-stat-label">{{
                            $t('product.price.metrics.average')
                          }}</span>
                          <span class="product-price__metrics-stat-value">
                            {{
                              formatStat(
                                newStats.average,
                                bestNewOffer?.currency ??
                                  props.offers?.bestPrice?.currency
                              )
                            }}
                          </span>
                        </div>
                      </div>
                      <div class="product-price__metrics-row">
                        <v-icon
                          :icon="mdiTrendingUp"
                          size="20"
                          class="product-price__metrics-stat-icon"
                          aria-hidden="true"
                        />
                        <div class="product-price__metrics-stat-text">
                          <span class="product-price__metrics-stat-label">{{
                            $t('product.price.metrics.highest')
                          }}</span>
                          <span class="product-price__metrics-stat-value">
                            {{
                              formatStat(
                                newStats.max,
                                bestNewOffer?.currency ??
                                  props.offers?.bestPrice?.currency
                              )
                            }}
                          </span>
                        </div>
                      </div>
                    </div>
                  </div>
                </div>
              </v-col>
              <v-col cols="12" lg="8">
                <!-- Holds the height of the chart from the server HTML until its code is loaded (GOU-5661). -->
                <div
                  v-if="!isTestEnvironment && hasNewHistory"
                  class="product-price__chart-frame"
                >
                  <ClientOnly>
                    <template #default>
                      <VueECharts
                        v-if="newChartOption && chartVisibility.new"
                        :option="newChartOption"
                        :autoresize="true"
                        class="product-price__chart"
                        @click="handleNewChartClick"
                      />
                      <div v-else class="product-price__chart-placeholder" />
                    </template>
                    <template #fallback>
                      <div class="product-price__chart-placeholder" />
                    </template>
                  </ClientOnly>
                </div>
                <p
                  v-else-if="!hasNewHistory"
                  class="product-price__charts-empty-message product-price__charts-empty-message--inline"
                >
                  {{ $t('product.price.noHistory') }}
                </p>
                <template v-else>
                  <div
                    v-if="newChartOption"
                    class="echart-stub"
                    :data-option="JSON.stringify(newChartOption)"
                  ></div>
                  <div v-else class="product-price__chart-placeholder" />
                </template>
                <!-- Commercial Events Card Support -->
                <v-card
                  v-if="displaySelectedCommercialEvent"
                  class="product-price__event-card"
                  variant="tonal"
                >
                  <div class="product-price__event-card-header">
                    <div>
                      <p class="product-price__event-card-title">
                        {{ $t('product.price.events.detailsTitle') }}
                      </p>
                      <p class="product-price__event-card-label">
                        {{ displaySelectedCommercialEvent.label }}
                      </p>
                    </div>
                    <v-btn
                      variant="text"
                      size="small"
                      class="product-price__event-card-clear"
                      @click="clearSelectedCommercialEvent"
                    >
                      {{ $t('product.price.events.clearSelection') }}
                    </v-btn>
                  </div>
                  <p class="product-price__event-card-dates">
                    <span class="product-price__event-card-dates-label">
                      {{ $t('product.price.events.dateLabel') }}
                    </span>
                    {{ formatEventDateRange(displaySelectedCommercialEvent) }}
                  </p>
                </v-card>
              </v-col>
            </v-row>
          </article>

          <article
            v-if="showOccasionSection"
            ref="occasionChartCardRef"
            class="product-price__chart-card"
          >
            <header class="product-price__chart-header">
              <div class="product-price__chart-heading">
                <h4>{{ $t('product.price.occasionOffers') }}</h4>
              </div>
            </header>
            <v-row class="ma-0">
              <v-col cols="12" lg="4">
                <div class="product-price__metrics h-100 pa-4">
                  <a
                    v-if="bestOccasionOffer && bestOccasionOfferLink"
                    :href="bestOccasionOfferLink"
                    target="_blank"
                    :rel="AFFILIATE_LINK_REL"
                    :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
                    class="product-price__history-cta"
                    @click="
                      handleOfferRedirectClick(
                        bestOccasionOffer,
                        'price-history-cta',
                        bestOccasionOfferLink
                      )
                    "
                  >
                    <img
                      v-if="bestOccasionOffer.favicon"
                      :src="bestOccasionOffer.favicon"
                      :alt="bestOccasionOffer.datasourceName ?? ''"
                      class="product-price__history-cta-icon"
                    />
                    <v-icon
                      v-else
                      :icon="mdiRecycle"
                      size="24"
                      class="product-price__history-cta-icon"
                    />
                    <div class="product-price__history-cta-info">
                      <span class="product-price__history-cta-price">
                        {{
                          formatCurrency(
                            bestOccasionOffer.price,
                            bestOccasionOffer.currency
                          )
                        }}
                      </span>
                      <span class="product-price__history-cta-merchant">
                        {{ bestOccasionOffer.datasourceName }}
                      </span>
                      <span
                        v-if="isRefurbished(bestOccasionOffer.condition)"
                        class="product-price__history-cta-condition"
                      >
                        {{ $t('product.price.condition.REFURBISHED') }}
                      </span>
                    </div>
                    <v-icon :icon="mdiOpenInNew" size="18" />
                  </a>
                  <ProductPriceEmptyCard
                    v-else
                    :icon="mdiRecycle"
                    :label="$t('product.price.noOffers.occasion')"
                    :hint="lastKnownOccasionPriceLabel"
                  />
                  <div
                    v-if="bestOccasionOffer && bestOccasionOfferLink"
                    class="product-price__history-cta-mentions"
                  >
                    <ProductOfferMentions
                      :offer="bestOccasionOffer"
                      :best-among="
                        offersOfBucket(offers?.offersByCondition, 'occasion')
                      "
                    />
                    <ProductOfferReportLink
                      :gtin="productGtin"
                      :merchant="bestOccasionOffer.datasourceName"
                    />
                  </div>
                  <div
                    v-if="occasionStats"
                    class="product-price__metrics-summary"
                  >
                    <div class="product-price__metrics-list">
                      <div class="product-price__metrics-row">
                        <v-icon
                          :icon="mdiTrendingDown"
                          size="20"
                          class="product-price__metrics-stat-icon"
                          aria-hidden="true"
                        />
                        <div class="product-price__metrics-stat-text">
                          <span class="product-price__metrics-stat-label">{{
                            $t('product.price.metrics.lowest')
                          }}</span>
                          <span class="product-price__metrics-stat-value">
                            {{
                              formatStat(
                                occasionStats.min,
                                bestOccasionOffer?.currency ??
                                  props.offers?.bestPrice?.currency
                              )
                            }}
                          </span>
                        </div>
                      </div>
                      <div class="product-price__metrics-row">
                        <v-icon
                          :icon="mdiChartLine"
                          size="20"
                          class="product-price__metrics-stat-icon"
                          aria-hidden="true"
                        />
                        <div class="product-price__metrics-stat-text">
                          <span class="product-price__metrics-stat-label">{{
                            $t('product.price.metrics.average')
                          }}</span>
                          <span class="product-price__metrics-stat-value">
                            {{
                              formatStat(
                                occasionStats.average,
                                bestOccasionOffer?.currency ??
                                  props.offers?.bestPrice?.currency
                              )
                            }}
                          </span>
                        </div>
                      </div>
                      <div class="product-price__metrics-row">
                        <v-icon
                          :icon="mdiTrendingUp"
                          size="20"
                          class="product-price__metrics-stat-icon"
                          aria-hidden="true"
                        />
                        <div class="product-price__metrics-stat-text">
                          <span class="product-price__metrics-stat-label">{{
                            $t('product.price.metrics.highest')
                          }}</span>
                          <span class="product-price__metrics-stat-value">
                            {{
                              formatStat(
                                occasionStats.max,
                                bestOccasionOffer?.currency ??
                                  props.offers?.bestPrice?.currency
                              )
                            }}
                          </span>
                        </div>
                      </div>
                    </div>
                  </div>
                </div>
              </v-col>
              <v-col cols="12" lg="8">
                <div
                  v-if="!isTestEnvironment && hasOccasionHistory"
                  class="product-price__chart-frame"
                >
                  <ClientOnly>
                    <template #default>
                      <VueECharts
                        v-if="occasionChartOption && chartVisibility.occasion"
                        :option="occasionChartOption"
                        :autoresize="true"
                        class="product-price__chart"
                      />
                      <div v-else class="product-price__chart-placeholder" />
                    </template>
                    <template #fallback>
                      <div class="product-price__chart-placeholder" />
                    </template>
                  </ClientOnly>
                </div>
                <p
                  v-else-if="!hasOccasionHistory"
                  class="product-price__charts-empty-message product-price__charts-empty-message--inline"
                >
                  {{ $t('product.price.noHistory') }}
                </p>
                <template v-else>
                  <div
                    v-if="occasionChartOption"
                    class="echart-stub"
                    :data-option="JSON.stringify(occasionChartOption)"
                  ></div>
                  <div v-else class="product-price__chart-placeholder" />
                </template>
              </v-col>
            </v-row>
          </article>

          <p
            v-if="visibleChartsCount === 0"
            class="product-price__charts-empty-message"
          >
            {{ $t('product.price.noHistory') }}
          </p>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { resolveOfferShippingLabels } from '~/utils/_offer-shipping'
import {
  computed,
  defineAsyncComponent,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue'
import type { PropType } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  formatLocalizedDay,
  startOfParisDay,
} from '~~/shared/utils/localized-day'
import {
  mdiAccountMultipleCheckOutline,
  mdiAlertOutline,
  mdiChartLine,
  mdiInformationOutline,
  mdiOpenInNew,
  mdiRecycle,
  mdiStore,
  mdiTagOffOutline,
  mdiTrendingDown,
  mdiTrendingUp,
  mdiTrophyOutline,
} from '@mdi/js'
import { useAnalytics } from '~/composables/useAnalytics'
import { useProductPriceTrend } from '~/composables/useProductPriceTrend'
import {
  resolveOfferHref,
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
  formatPrice,
  openAffiliateLinkInNewTab,
  NEW_CONDITION_COLOR,
  OCCASION_CONDITION_COLOR,
} from '~/utils/_product-pricing'
import type {
  CustomSeriesRenderItemAPI,
  CustomSeriesRenderItemParams,
  ECElementEvent,
} from 'echarts'
import type {
  ProductDto,
  CommercialEvent,
  ProductAggregatedPriceDto,
  ProductAggregatedPriceDtoConditionEnum,
} from '~~/shared/api-client'
import {
  OFFER_CONDITIONS,
  isRefurbished,
  offersOfBucket,
} from '~~/shared/utils/offer-condition'
import { ensureECharts } from '~/utils/echarts-loader'
import type { ChartColorKey } from '~~/config/theme/palettes'
import { useChartColors } from '~/composables/useChartColors'
import ProductPriceEmptyCard from '~/components/product/ProductPriceEmptyCard.vue'
import ProductPriceVerdict from '~/components/product/ProductPriceVerdict.vue'
import ProductOfferMentions from '~/components/product/ProductOfferMentions.vue'
import ProductOfferReportLink from '~/components/product/ProductOfferReportLink.vue'
import ProductAmazonSearchLink from '~/components/product/ProductAmazonSearchLink.vue'
import PriceTaxNotice from '~/components/shared/ui/PriceTaxNotice.vue'

// Phones only: the pages of the other categories do not load it
const ProductVariantGrid = defineAsyncComponent(
  () => import('~/components/product/ProductVariantGrid.vue')
)

let echartsRegistered = false

const VueECharts = defineAsyncComponent(async () => {
  if (import.meta.client) {
    const echarts = await ensureECharts([
      'LineChart',
      'CustomChart',
      'GridComponent',
      'TooltipComponent',
      'DataZoomComponent',
      'CanvasRenderer',
    ])

    if (echarts && !echartsRegistered) {
      echartsRegistered = true
      const { core, modules } = echarts
      core.use(modules)
    }
  }

  const module = await import(
    /* webpackChunkName: "vendor-echarts" */ 'vue-echarts'
  )

  return module.default
})

const props = defineProps({
  sectionId: {
    type: String,
    default: 'prix',
  },
  offers: {
    type: Object as PropType<ProductDto['offers']>,
    required: true,
  },
  commercialEvents: {
    type: Array as PropType<CommercialEvent[]>,
    default: () => [],
  },
  product: {
    type: Object as PropType<ProductDto>,
    default: undefined,
  },
  /**
   * Show the Amazon search link of a product without offer here, when the
   * hero pricing panel (its usual place) is hidden (GOU-1396).
   */
  showAmazonSearchLink: {
    type: Boolean,
    default: false,
  },
})

const computedProduct = computed<ProductDto>(
  () => props.product || ({ offers: props.offers } as ProductDto)
)

const { locale, n, t } = useI18n()
const marketCurrency = useMarketCurrency()
const { resolveShownTrend, resolvePriceTrendLabel } = useProductPriceTrend()
const {
  trackProductRedirect,
  trackAffiliateClick,
  trackSectionView,
  extractTokenFromLink,
  isClientContribLink,
} = useAnalytics()

type HistoryEntry = { timestamp: number; price: number }

const newChartCardRef = ref<HTMLElement | null>(null)
const occasionChartCardRef = ref<HTMLElement | null>(null)

const isTestEnvironment = Boolean(process.env.VITEST)

const chartVisibility = ref({
  new: isTestEnvironment,
  occasion: isTestEnvironment,
})
const chartTrackedVisibility = ref({
  new: false,
  occasion: false,
})
let chartObserver: IntersectionObserver | null = null

const normalizeHistoryEntries = (
  entries?: Array<{ timestamp?: number | null; price?: number | null }>
): HistoryEntry[] =>
  (entries ?? [])
    .map(entry => ({
      timestamp:
        typeof entry.timestamp === 'number'
          ? entry.timestamp
          : Number(entry.timestamp ?? Number.NaN),
      price:
        typeof entry.price === 'number'
          ? entry.price
          : Number(entry.price ?? Number.NaN),
    }))
    .filter(
      (entry): entry is HistoryEntry =>
        Number.isFinite(entry.timestamp) && Number.isFinite(entry.price)
    )

const MIN_HISTORY_POINTS = 3

const newHistory = computed(() =>
  normalizeHistoryEntries(props.offers?.newHistory?.entries)
)
const occasionHistory = computed(() =>
  normalizeHistoryEntries(props.offers?.occasionHistory?.entries)
)

const hasNewHistory = computed(
  () => newHistory.value.length >= MIN_HISTORY_POINTS
)
const hasOccasionHistory = computed(
  () => occasionHistory.value.length >= MIN_HISTORY_POINTS
)

const showNewSection = computed(
  () => hasNewHistory.value || Boolean(bestNewOffer.value)
)
const showOccasionSection = computed(
  () => hasOccasionHistory.value || Boolean(bestOccasionOffer.value)
)

type ResolvedCommercialEvent = {
  id: string
  label: string
  /** Bounds of the drawn band, `end` excluded. */
  start: number
  end: number
  /** Days written in the texts, both included. */
  firstDay: number
  lastDay: number
  colorKey: ChartColorKey
}

type PackedCommercialEvent = ResolvedCommercialEvent & { rowIndex: number }

const EVENT_COLOR_KEYS: ChartColorKey[] = [
  'chart-event-1',
  'chart-event-2',
  'chart-event-3',
  'chart-event-4',
]
const EVENT_LABEL_ROW_HEIGHT = 26

const EVENT_BAND_PADDING = 6
const EVENT_BAND_GAP = 10
const EVENT_MIN_WIDTH = 2

// Without `bottom`, ECharts lays the slider over the axis dates (GOU-5207).
// It draws its 7 px move bar at the place of the slider and pushes the slider
// down by as much: `bottom` keeps that room, or the canvas cuts the slider.
const ZOOM_SLIDER_HEIGHT = 18
const ZOOM_SLIDER_BOTTOM = 11
const CHART_GRID_BOTTOM = 58
// Room for the date ECharts writes outside each handle on hover.
const ZOOM_SLIDER_SIDE_MARGIN = 64

const hashLabel = (label: string) =>
  label.split('').reduce((acc, char) => (acc * 31 + char.charCodeAt(0)) | 0, 0)

const { chartColor } = useChartColors()

const resolveEventColorKey = (label: string, index: number) => {
  if (!label) {
    return EVENT_COLOR_KEYS[index % EVENT_COLOR_KEYS.length]!
  }

  const hash = Math.abs(hashLabel(label))
  return EVENT_COLOR_KEYS[hash % EVENT_COLOR_KEYS.length]!
}

const formatDay = (value: number) =>
  formatLocalizedDay(value, locale.value, { day: 'numeric', month: 'short' })

const formatAxisLabel = (value: number) => {
  const numericValue = Number(value)
  if (!Number.isFinite(numericValue)) {
    return ''
  }

  return formatDay(numericValue)
}

const resolvedEvents = computed<ResolvedCommercialEvent[]>(() =>
  props.commercialEvents
    .map((event, index) => {
      const startDate = event.startDate
        ? new Date(event.startDate).getTime()
        : Number.NaN
      const endDate = event.endDate
        ? new Date(event.endDate).getTime()
        : Number.NaN
      const label = event.label?.trim() || t('product.price.events.untitled')

      if (
        !Number.isFinite(startDate) ||
        !Number.isFinite(endDate) ||
        startDate > endDate
      ) {
        return null
      }

      const firstDay = startOfParisDay(startDate)
      const lastDay = startOfParisDay(endDate)

      return {
        id: `${label}-${firstDay}-${lastDay}-${index}`,
        label,
        start: firstDay,
        end: startOfParisDay(endDate, 1),
        firstDay,
        lastDay,
        colorKey: resolveEventColorKey(label, index),
      }
    })
    .filter((event): event is ResolvedCommercialEvent => event !== null)
)

const resolvePeriod = (entries: HistoryEntry[]) => {
  const timestamps = entries.map(entry => entry.timestamp)
  return { min: Math.min(...timestamps), max: Math.max(...timestamps) }
}

// Only the events of the price history, cut at its first and last points.
const periodEvents = computed<ResolvedCommercialEvent[]>(() => {
  if (!hasNewHistory.value) {
    return []
  }

  const { min, max } = resolvePeriod(newHistory.value)
  return resolvedEvents.value
    .map(event => ({
      ...event,
      start: Math.max(event.start, min),
      end: Math.min(event.end, max),
    }))
    .filter(event => event.start < event.end)
})

const hasCommercialEvents = computed(() => periodEvents.value.length > 0)
const showCommercialEvents = ref(true)
const displayCommercialEvents = computed(
  () => showCommercialEvents.value && hasCommercialEvents.value
)

const selectedCommercialEventId = ref<string | null>(null)
const selectedCommercialEvent = computed(() =>
  periodEvents.value.find(event => event.id === selectedCommercialEventId.value)
)

const displaySelectedCommercialEvent = computed(() =>
  displayCommercialEvents.value ? selectedCommercialEvent.value : null
)

watch(showCommercialEvents, isEnabled => {
  if (!isEnabled) {
    selectedCommercialEventId.value = null
  }
})

const formatEventDate = formatDay

const formatEventDateRange = (
  event: Pick<ResolvedCommercialEvent, 'firstDay' | 'lastDay'>
) => {
  if (event.firstDay === event.lastDay) {
    return t('product.price.events.singleDay', {
      date: formatEventDate(event.firstDay),
    })
  }

  return t('product.price.events.dateRange', {
    start: formatEventDate(event.firstDay),
    end: formatEventDate(event.lastDay),
  })
}

const clearSelectedCommercialEvent = () => {
  selectedCommercialEventId.value = null
}

const newChartOption = computed(() =>
  hasNewHistory.value
    ? buildChartOption(
        newHistory.value,
        displayCommercialEvents.value ? periodEvents.value : [],
        {
          enableEventBand: displayCommercialEvents.value,
          selectedEventId: selectedCommercialEventId.value,
        }
      )
    : null
)
const occasionChartOption = computed(() =>
  hasOccasionHistory.value
    ? buildChartOption(occasionHistory.value, [], { enableEventBand: false })
    : null
)

const visibleChartsCount = computed(
  () => [showNewSection.value, showOccasionSection.value].filter(Boolean).length
)

const observeCharts = () => {
  if (chartObserver || (!hasNewHistory.value && !hasOccasionHistory.value)) {
    return
  }

  if (isTestEnvironment) {
    chartVisibility.value.new = hasNewHistory.value
    chartVisibility.value.occasion = hasOccasionHistory.value
    return
  }

  if (!import.meta.client) {
    return
  }

  if (typeof IntersectionObserver === 'undefined') {
    chartVisibility.value.new = hasNewHistory.value
    chartVisibility.value.occasion = hasOccasionHistory.value
    if (hasNewHistory.value && !chartTrackedVisibility.value.new) {
      chartTrackedVisibility.value.new = true
      trackSectionView({
        sectionId: `${props.sectionId}-new-history`,
        page: 'product',
        label: 'new-history',
      })
    }
    if (hasOccasionHistory.value && !chartTrackedVisibility.value.occasion) {
      chartTrackedVisibility.value.occasion = true
      trackSectionView({
        sectionId: `${props.sectionId}-occasion-history`,
        page: 'product',
        label: 'occasion-history',
      })
    }
    return
  }

  chartObserver = new IntersectionObserver(
    entries => {
      entries.forEach(entry => {
        if (!entry.isIntersecting || entry.intersectionRatio < 0.3) {
          return
        }

        if (entry.target === newChartCardRef.value) {
          chartVisibility.value.new = true
          chartObserver?.unobserve(entry.target)
          if (!chartTrackedVisibility.value.new) {
            chartTrackedVisibility.value.new = true
            trackSectionView({
              sectionId: `${props.sectionId}-new-history`,
              page: 'product',
              label: 'new-history',
            })
          }
        }

        if (entry.target === occasionChartCardRef.value) {
          chartVisibility.value.occasion = true
          chartObserver?.unobserve(entry.target)
          if (!chartTrackedVisibility.value.occasion) {
            chartTrackedVisibility.value.occasion = true
            trackSectionView({
              sectionId: `${props.sectionId}-occasion-history`,
              page: 'product',
              label: 'occasion-history',
            })
          }
        }
      })
    },
    { threshold: 0.3 }
  )

  if (newChartCardRef.value) {
    chartObserver.observe(newChartCardRef.value)
  }

  if (occasionChartCardRef.value) {
    chartObserver.observe(occasionChartCardRef.value)
  }
}

onMounted(() => {
  observeCharts()
})

type HistoryStats = {
  average: number
  min: number
  max: number
}

const computeHistoryStats = (entries: HistoryEntry[]): HistoryStats | null => {
  if (!entries.length) {
    return null
  }

  const prices = entries.map(entry => entry.price)
  const min = Math.min(...prices)
  const max = Math.max(...prices)
  const average = prices.reduce((acc, price) => acc + price, 0) / prices.length

  return { min, max, average }
}

const newStats = computed(() =>
  hasNewHistory.value ? computeHistoryStats(newHistory.value) : null
)
const occasionStats = computed(() =>
  hasOccasionHistory.value ? computeHistoryStats(occasionHistory.value) : null
)

const bestNewOffer = computed(() => props.offers?.bestNewOffer ?? null)
const bestOccasionOffer = computed(
  () => props.offers?.bestOccasionOffer ?? null
)

// Explicit UTC zone: SSR runs in UTC and an implicit zone breaks hydration.
const lastKnownPriceDateFormatter = computed(
  () =>
    new Intl.DateTimeFormat(locale.value, {
      day: 'numeric',
      month: 'long',
      year: 'numeric',
      timeZone: 'UTC',
    })
)

/**
 * Dates the last known price when no offer is live, so the price statistics
 * are not read as a current price next to the "no offers" notice. The price is
 * the most recent history point; the date is when an offer was last seen
 * (`lastOfferSeen`), since the history only records price changes (GOU-1699).
 */
const buildLastKnownPriceLabel = (
  entries: HistoryEntry[],
  lastOfferSeen: number | null | undefined
): string | null => {
  const latest = entries.reduce<HistoryEntry | null>(
    (acc, entry) => (!acc || entry.timestamp > acc.timestamp ? entry : acc),
    null
  )

  if (!latest) {
    return null
  }

  const lastSeen =
    typeof lastOfferSeen === 'number' && lastOfferSeen > latest.timestamp
      ? lastOfferSeen
      : latest.timestamp

  return String(
    t('product.price.lastKnownPrice', {
      price: formatCurrency(
        latest.price,
        props.offers?.bestPrice?.currency ?? marketCurrency
      ),
      date: lastKnownPriceDateFormatter.value.format(new Date(lastSeen)),
    })
  )
}

const lastKnownNewPriceLabel = computed(() =>
  bestNewOffer.value
    ? null
    : buildLastKnownPriceLabel(newHistory.value, props.offers?.newLastOfferSeen)
)
const lastKnownOccasionPriceLabel = computed(() =>
  bestOccasionOffer.value
    ? null
    : buildLastKnownPriceLabel(
        occasionHistory.value,
        props.offers?.occasionLastOfferSeen
      )
)

const affiliationContentPath = useAffiliationContentPath()

const resolveOfferLink = (
  offer: ProductAggregatedPriceDto | null | undefined
): string | null => {
  if (!offer || typeof offer !== 'object') {
    return null
  }

  return resolveOfferHref(offer, affiliationContentPath.value) ?? null
}

const bestNewOfferLink = computed(() => resolveOfferLink(bestNewOffer.value))
const bestOccasionOfferLink = computed(() =>
  resolveOfferLink(bestOccasionOffer.value)
)

const productGtin = computed(
  () => props.product?.gtin ?? props.product?.base?.gtin
)
const productVertical = computed(() => props.product?.base?.vertical ?? null)
const productCategorySlug = computed(() => {
  const fullSlug = props.product?.fullSlug?.trim()
  if (!fullSlug) {
    return null
  }

  return fullSlug.split('/').filter(Boolean)[0] ?? null
})

// The keys of `offersByCondition` are the back-end `ProductCondition` values, which the
// generated client types as plain strings.
const isOfferCondition = (
  value: string
): value is ProductAggregatedPriceDtoConditionEnum =>
  OFFER_CONDITIONS.includes(value)

const allOffers = computed(() => {
  const byCondition = props.offers?.offersByCondition ?? {}
  const list: Array<
    ProductAggregatedPriceDto & {
      condition: ProductAggregatedPriceDtoConditionEnum
    }
  > = []

  for (const [condition, offers] of Object.entries(byCondition)) {
    if (isOfferCondition(condition) && Array.isArray(offers)) {
      offers.forEach(offer => {
        list.push({ ...offer, condition })
      })
    }
  }

  // Sort by price ascending
  return list.sort((a, b) => (a.price ?? 0) - (b.price ?? 0))
})

const showNoOffersBanner = computed(
  () => !allOffers.value.length && !bestNewOffer.value
)

const amazonSearchLink = computed(() => props.offers?.amazonSearchLink ?? null)

const competitionLevel = computed(() => {
  const count = allOffers.value.length

  if (count < 2) {
    return {
      tone: 'low',
      icon: mdiAlertOutline,
      labelKey: 'product.price.competition.low',
      descriptionKey: 'product.price.competition.lowDescription',
      color: 'warning',
    }
  }

  if (count > 4) {
    return {
      tone: 'super',
      icon: mdiTrophyOutline,
      labelKey: 'product.price.competition.super',
      descriptionKey: 'product.price.competition.superDescription',
      color: 'success',
    }
  }

  // 2-4 offers
  return {
    tone: 'correct',
    icon: mdiAccountMultipleCheckOutline,
    labelKey: 'product.price.competition.correct',
    descriptionKey: 'product.price.competition.correctDescription',
    color: 'info',
  }
})

const offersTitle = computed(() => {
  if (!allOffers.value.length) {
    return t('product.price.bestOffers')
  }

  const conditions = new Set(allOffers.value.map(o => o.condition))
  const hasNew = conditions.has('NEW')
  // If we have NEW and nothing else
  if (hasNew && conditions.size === 1) {
    return t('product.price.newOffersOnly')
  }
  // If we don't have NEW but have others (USED, REFURBISHED...)
  if (!hasNew && conditions.size > 0) {
    return t('product.price.usedOffersOnly')
  }

  return t('product.price.bestOffers')
})

const offersHeaders = [
  {
    title: t('product.price.table.merchant'),
    key: 'merchant',
    sortable: true,
  },
  {
    title: t('product.price.table.price'),
    key: 'price',
    sortable: true,
  },
  {
    title: t('product.price.table.shipping'),
    key: 'shipping',
    sortable: false,
  },
  {
    title: t('product.price.table.condition'),
    key: 'condition',
    sortable: true,
  },
  { title: '', key: 'actions', sortable: false, align: 'end' as const },
]

const onRowClick = (
  event: PointerEvent,
  { item }: { item: ProductAggregatedPriceDto }
) => {
  const target = event.target as HTMLElement
  if (target.closest('.v-btn') || target.closest('a')) {
    return
  }

  const link = resolveOfferLink(item)
  if (link) {
    handleOfferRedirectClick(item, 'offers-table', link)
    // Whole-row click convenience opening the same href as the row's real
    // `AFFILIATE_LINK_REL` anchor (item.actions slot above), which is the
    // crawlable rel="sponsored ..." link; same rel and referrer policy.
    openAffiliateLinkInNewTab(link)
  }
}

const resolveOfferRank = (offer: ProductAggregatedPriceDto | null) => {
  if (!offer) {
    return null
  }

  const index = allOffers.value.findIndex(
    item =>
      item.affiliationToken === offer.affiliationToken &&
      item.datasourceName === offer.datasourceName &&
      item.price === offer.price &&
      item.condition === offer.condition
  )

  return index >= 0 ? index + 1 : null
}

const handleOfferRedirectClick = (
  offer: ProductAggregatedPriceDto | null,
  placement: string,
  link?: string | null
) => {
  if (!isClientContribLink(link)) {
    return
  }

  trackProductRedirect({
    token: extractTokenFromLink(link),
    placement,
    source: offer?.datasourceName ?? null,
    url: link,
  })

  trackAffiliateClick({
    token: extractTokenFromLink(link),
    url: link,
    merchantName: offer?.datasourceName ?? null,
    placement,
    productId: productGtin.value ?? null,
    gtin: productGtin.value ?? null,
    vertical: productVertical.value,
    categorySlug: productCategorySlug.value,
    offerRank: resolveOfferRank(offer),
    price: offer?.price ?? null,
    currency: offer?.currency ?? null,
    condition: offer?.condition ?? null,
  })
}

const formatStat = (
  value?: number | null,
  currency: string = marketCurrency
) =>
  value == null || Number.isNaN(value)
    ? '—'
    : n(value, { style: 'currency', currency, maximumFractionDigits: 2 })

const newTrendLabel = computed(() =>
  resolvePriceTrendLabel(
    resolveShownTrend(props.offers?.newTrend, bestNewOffer.value),
    bestNewOffer.value?.currency ??
      props.offers?.bestPrice?.currency ??
      marketCurrency
  )
)

const packCommercialEvents = (events: ResolvedCommercialEvent[]) => {
  const sorted = [...events].sort((first, second) => {
    if (first.start !== second.start) {
      return first.start - second.start
    }

    const firstDuration = first.end - first.start
    const secondDuration = second.end - second.start
    return secondDuration - firstDuration
  })

  const rowEndTimes: number[] = []
  const packed: PackedCommercialEvent[] = []

  sorted.forEach(event => {
    const rowIndex = rowEndTimes.findIndex(endTime => endTime <= event.start)

    if (rowIndex === -1) {
      rowEndTimes.push(event.end)
      packed.push({ ...event, rowIndex: rowEndTimes.length - 1 })
    } else {
      rowEndTimes[rowIndex] = event.end
      packed.push({ ...event, rowIndex })
    }
  })

  return { packed, rowCount: rowEndTimes.length }
}

// echarts types `coordSys` by its `type` only; on a cartesian2d grid it also
// carries the grid rectangle used to clip the event blocks.
type CartesianCoordSys = CustomSeriesRenderItemParams['coordSys'] & {
  x: number
  width: number
}

const isCartesianCoordSys = (
  coordSys: CustomSeriesRenderItemParams['coordSys']
): coordSys is CartesianCoordSys =>
  'x' in coordSys &&
  typeof coordSys.x === 'number' &&
  'width' in coordSys &&
  typeof coordSys.width === 'number'

const buildDataZoom = () => {
  // The history only records price changes: a window between two records still
  // needs the points outside it to draw the line and to scale the prices.
  const filterMode = 'none'

  return [
    // Otherwise a finger that starts on the chart cannot scroll the page.
    { type: 'inside', filterMode, preventDefaultMouseMove: false },
    {
      type: 'slider',
      filterMode,
      height: ZOOM_SLIDER_HEIGHT,
      bottom: ZOOM_SLIDER_BOTTOM,
      left: ZOOM_SLIDER_SIDE_MARGIN,
      right: ZOOM_SLIDER_SIDE_MARGIN,
      labelFormatter: formatAxisLabel,
      textStyle: { color: chartColor('chart-label') },
      backgroundColor: 'transparent',
      fillerColor: chartColor('chart-price-line', 0),
      borderColor: chartColor('chart-neutral', 0.38),
      handleStyle: {
        color: chartColor('chart-zoom-handle'),
        borderColor: chartColor('chart-price-line'),
        borderWidth: 2,
      },
      moveHandleStyle: {
        color: chartColor('chart-price-line'),
      },
      dataBackground: {
        lineStyle: { color: chartColor('chart-price-overview', 0.35) },
        areaStyle: { color: chartColor('chart-price-overview', 0) },
      },
      selectedDataBackground: {
        lineStyle: { color: chartColor('chart-price-overview') },
        areaStyle: { color: chartColor('chart-price-overview', 0.35) },
      },
    },
  ]
}

const buildChartOption = (
  entries: HistoryEntry[],
  events: ResolvedCommercialEvent[],
  config: { enableEventBand: boolean; selectedEventId?: string | null }
) => {
  if (entries.length < MIN_HISTORY_POINTS) {
    return null
  }

  const data = entries.map(entry => [entry.timestamp, entry.price])
  const currency = props.offers?.bestPrice?.currency ?? marketCurrency
  const labelColor = chartColor('chart-label')
  const dateAxisLabel = {
    color: labelColor,
    formatter: formatAxisLabel,
    hideOverlap: true,
  }
  const axisLine = { lineStyle: { color: chartColor('chart-neutral') } }
  const splitLine = {
    lineStyle: { color: chartColor('chart-neutral', 0.35) },
  }

  const baseOption = {
    tooltip: {
      trigger: 'axis',
      // On a phone, it would leave the chart and be cut by the screen.
      confine: true,
      valueFormatter: (value: number | string) =>
        n(Number(value), {
          style: 'currency',
          currency,
          maximumFractionDigits: 2,
        }),
      axisPointer: {
        type: 'line',
        // Also the heading of the tooltip: ECharts writes a raw date by default.
        label: {
          formatter: ({ value }: { value: number }) => formatAxisLabel(value),
        },
      },
    },
    dataZoom: buildDataZoom(),
  }

  const lineSeries = {
    type: 'line',
    data,
    smooth: true,
    showSymbol: false,
    lineStyle: {
      width: 3,
      color: chartColor('chart-price-line'),
    },
    areaStyle: {
      color: chartColor('chart-price-line', 0.12),
    },
    emphasis: { focus: 'series' },
  }

  const buildOption = (top: number, eventSeries: object[] = []) => ({
    ...baseOption,
    grid: { left: 40, right: 24, top, bottom: CHART_GRID_BOTTOM },
    xAxis: {
      type: 'time',
      axisLine,
      axisLabel: dateAxisLabel,
    },
    yAxis: {
      type: 'value',
      axisLine,
      splitLine,
      axisLabel: {
        color: labelColor,
        formatter: (value: number) =>
          n(Number(value), {
            style: 'currency',
            currency,
            maximumFractionDigits: 0,
          }),
      },
    },
    series: [lineSeries, ...eventSeries],
  })

  if (!config.enableEventBand || events.length === 0) {
    return buildOption(48)
  }

  const { packed, rowCount } = packCommercialEvents(events)
  const eventBandHeight =
    Math.max(rowCount, 1) * EVENT_LABEL_ROW_HEIGHT + EVENT_BAND_PADDING * 2
  const eventBandTop = 18
  const mainChartTop = eventBandTop + eventBandHeight + EVENT_BAND_GAP
  const eventRowSpan = eventBandHeight / Math.max(rowCount, 1)
  const eventRowHeight = Math.max(EVENT_LABEL_ROW_HEIGHT - 6, eventRowSpan - 6)

  const eventSeriesData = packed.map(event => ({
    value: [
      event.start,
      event.end,
      event.rowIndex,
      event.label,
      event.colorKey,
      event.id,
      event.firstDay,
      event.lastDay,
    ],
  }))

  // The band is drawn above the grid of the prices, on their own date axis: a
  // second grid drifts, as ECharts narrows this one to fit the price labels.
  return buildOption(mainChartTop, [
    {
      type: 'custom',
      name: 'commercial-events-blocks',
      renderItem: (
        params: CustomSeriesRenderItemParams,
        api: CustomSeriesRenderItemAPI
      ) => {
        const start = Number(api.value(0))
        const end = Number(api.value(1))
        const rowIndex = Number(api.value(2))
        const colorKey = String(api.value(4)) as ChartColorKey
        const eventId = String(api.value(5))
        const isSelected = eventId === config.selectedEventId

        if (!isCartesianCoordSys(params.coordSys)) {
          return null
        }

        const [rectX = 0] = api.coord([start, 0])
        const [endX = 0] = api.coord([end, 0])
        const rectWidth = Math.max(endX - rectX, EVENT_MIN_WIDTH)
        const rectY =
          eventBandTop + (rowIndex + 0.5) * eventRowSpan - eventRowHeight / 2

        const clipX = Math.max(rectX, params.coordSys.x)
        const clipRight = Math.min(
          rectX + rectWidth,
          params.coordSys.x + params.coordSys.width
        )
        const clipWidth = clipRight - clipX

        if (clipWidth <= 0) {
          return null
        }

        const fillOpacity = isSelected ? 0.32 : 0.22
        const borderOpacity = isSelected ? 0.95 : 0.6

        return {
          type: 'rect',
          shape: {
            x: clipX,
            y: rectY,
            width: clipWidth,
            height: eventRowHeight,
            r: 4,
          },
          style: {
            fill: chartColor(colorKey, fillOpacity),
            stroke: chartColor(colorKey, borderOpacity),
            lineWidth: isSelected ? 2 : 1,
          },
        }
      },
      data: eventSeriesData,
      encode: { x: [0, 1], y: [] },
      tooltip: {
        trigger: 'item',
        formatter: (params: { value: Array<string | number> }) => {
          const label = String(params.value?.[3] ?? '')
          const firstDay = Number(params.value?.[6])
          const lastDay = Number(params.value?.[7])
          const dateRange =
            Number.isFinite(firstDay) && Number.isFinite(lastDay)
              ? formatEventDateRange({ firstDay, lastDay })
              : ''
          return `<strong>${label}</strong><br/>${dateRange}`
        },
      },
    },
  ])
}

const handleNewChartClick = (params: ECElementEvent) => {
  if (params.seriesType !== 'custom' || !Array.isArray(params.value)) {
    return
  }

  const eventId = String(params.value[5] ?? '')
  selectedCommercialEventId.value = eventId || null
}

const resolveShipping = (offer: ProductAggregatedPriceDto) =>
  resolveOfferShippingLabels(offer, t, n)

const formatCurrency = (
  value?: number | null,
  currency: string = marketCurrency
) => {
  if (value == null || Number.isNaN(value)) {
    return '-'
  }

  return formatPrice(value, n, currency)
}

onBeforeUnmount(() => {
  chartObserver?.disconnect()
})
</script>

<style scoped>
.product-price {
  display: flex;
  flex-direction: column;
  gap: 2rem;
}

.product-price__subtitle-h3 {
  font-size: 1.25rem;
  font-weight: 700;
  color: rgb(var(--v-theme-text-primary));
}

.product-price__best-offer-card {
  border-radius: 24px;
  overflow: hidden;
  transition:
    transform 0.2s ease,
    box-shadow 0.2s ease;
}

.product-price__best-offer-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 12px 32px rgba(var(--v-theme-primary), 0.25);
}

.product-price__cta-btn {
  border-radius: 12px;
}

.product-price__offers-table {
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.12);
}

.product-price__offers-table :deep(tbody tr) {
  cursor: pointer;
}

/* DA v1 (GOU-4090): `secondary` is the gradient end, a fill and never text (3.1:1 in light, 2:1 in dark A);
   the occasion chip reads `text.link`, as couleurs.md maps it. */
.v-theme--nudger-v1 .product-price__condition--occasion,
.v-theme--dark-v1 .product-price__condition--occasion {
  color: rgb(var(--v-theme-text-link)) !important;
}

.product-price__no-offers {
  margin-top: 1rem;
  border-radius: 16px;
}

.product-price__amazon-search {
  margin-top: 0.75rem;
}

.product-price__tax-notice {
  color: rgb(var(--v-theme-text-secondary));
}

.product-price__competition-card {
  border-radius: 24px;
  padding: 1.5rem;
  background: rgba(var(--v-theme-surface-glass), 0.96);
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.12);
  box-shadow:
    0 12px 28px rgba(var(--v-theme-shadow-primary-600), 0.08),
    inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.04);
}

.product-price__competition-card--low {
  background: linear-gradient(
    135deg,
    rgba(var(--v-theme-surface-primary-050), 0.95),
    rgba(var(--v-theme-surface-muted), 0.9)
  );
}

.product-price__competition-card--correct {
  background: linear-gradient(
    135deg,
    rgba(var(--v-theme-surface-primary-080), 0.95),
    rgba(var(--v-theme-surface-glass), 0.9)
  );
}

.product-price__competition-card--super {
  background: linear-gradient(
    135deg,
    rgba(var(--v-theme-surface-primary-100), 0.95),
    rgba(var(--v-theme-surface-glass-strong), 0.92)
  );
}

.product-price__competition-content {
  display: grid;
  grid-template-columns: auto 1fr auto;
  gap: 1.5rem;
  align-items: center;
}

.product-price__competition-icon {
  width: 56px;
  height: 56px;
  border-radius: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(var(--v-theme-surface-primary-120), 0.85);
  color: rgb(var(--v-theme-text-on-accent));
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.1);
}

.product-price__competition-icon--low {
  background: rgba(var(--v-theme-surface-primary-080), 0.9);
}

.product-price__competition-icon--correct {
  background: rgba(var(--v-theme-surface-primary-100), 0.9);
}

.product-price__competition-icon--super {
  background: rgba(var(--v-theme-surface-primary-120), 0.95);
}

.product-price__competition-text {
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
}

.product-price__competition-eyebrow {
  margin: 0;
  font-size: 0.75rem;
  font-weight: 600;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: rgba(var(--v-theme-text-secondary), 0.85);
}

.product-price__competition-title {
  margin: 0;
  font-size: 1.1rem;
  font-weight: 700;
  color: rgb(var(--v-theme-text-primary));
}

.product-price__competition-subtitle {
  margin: 0;
  color: rgba(var(--v-theme-text-secondary), 0.9);
  font-size: 0.95rem;
}

.product-price__competition-count {
  font-weight: 600;
  border-radius: 999px;
}

.product-price__single-offer {
  border-radius: 24px;
}

.product-price__charts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 1.5rem;
}

.product-price__charts--single {
  grid-template-columns: 1fr;
}

.product-price__chart-card {
  background: rgba(var(--v-theme-surface-glass), 0.92);
  border-radius: 24px;
  padding: 1.5rem;
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.06);
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.product-price__chart-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 1rem;
  flex-wrap: wrap;
}

.product-price__chart-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
}

.product-price__events-toggle {
  margin: 0;
}

:deep(.product-price__events-toggle .v-label) {
  font-size: 0.9rem;
  color: rgba(var(--v-theme-text-secondary), 0.9);
}

.product-price__chart-heading h4 {
  margin: 0;
  font-size: 1.1rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.product-price__trend {
  font-size: 0.95rem;
  color: rgba(var(--v-theme-text-accent), 0.9);
}

.product-price__chart-frame {
  height: 310px;
}

.product-price__chart-placeholder {
  height: 310px;
  border-radius: 18px;
  background: rgba(148, 163, 184, 0.14);
}

/* Reusing existing metric styles for history cards */
.product-price__metrics {
  container: product-price-metrics / inline-size;
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
  padding-top: 0.75rem;
  border-top: 1px solid rgba(var(--v-theme-border-primary-strong), 0.12);
  align-items: center;
}

.product-price__metrics-summary {
  background: rgba(var(--v-theme-surface-primary-080), 0.65);
  border-radius: 20px;
  padding: 1rem 1.25rem;
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.08);
  width: min(100%, 520px);
}

.product-price__metrics-list {
  display: flex;
  flex-direction: column;
  gap: 0.85rem;
  margin: 0;
}

.product-price__metrics-row {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 0.85rem;
  align-items: center;
}

.product-price__metrics-stat-text {
  display: flex;
  flex-direction: column;
}

.product-price__metrics-stat-label {
  font-size: 0.85rem;
  color: rgba(var(--v-theme-text-tertiary), 0.9);
  text-transform: uppercase;
  letter-spacing: 0.06em;
}

/* At 0.9, `text.tertiary` gives 4.23:1 on the `surface.band` tint of the v1 light theme (GOU-4011). */
.v-theme--nudger-v1 .product-price__metrics-stat-label,
.v-theme--dark-v1 .product-price__metrics-stat-label {
  color: rgb(var(--v-theme-text-tertiary));
}

.product-price__metrics-stat-value {
  margin: 0;
  font-weight: 600;
  color: rgba(var(--v-theme-text-primary), 1);
}

.product-price__event-card {
  padding: 1rem;
  background: rgba(var(--v-theme-surface-glass), 0.85);
  border-radius: 16px;
}

.product-price__event-card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 1rem;
}

.product-price__event-card-title {
  margin: 0;
  font-size: 0.75rem;
  font-weight: 600;
  letter-spacing: 0.04em;
  text-transform: uppercase;
  color: rgba(var(--v-theme-text-secondary), 0.8);
}

.product-price__event-card-label {
  margin: 0.2rem 0 0;
  font-size: 1rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.product-price__event-card-dates {
  margin: 0.75rem 0 0;
  color: rgba(var(--v-theme-text-secondary), 0.9);
  font-size: 0.9rem;
}

.product-price__charts-empty-message {
  padding: 1.25rem 1.5rem;
  border-radius: 18px;
  background: rgba(var(--v-theme-surface-primary-050), 0.9);
  color: rgba(var(--v-theme-text-secondary), 0.9);
  border: 1px dashed rgba(var(--v-theme-border-primary-strong), 0.4);
}

.product-price__charts-empty-message--inline {
  margin: 1rem;
  font-size: 0.9rem;
}

@media (max-width: 768px) {
  .product-price__chart-header {
    align-items: stretch;
  }

  .product-price__competition-content {
    grid-template-columns: 1fr;
    gap: 1rem;
    text-align: left;
  }

  .product-price__competition-count {
    justify-self: flex-start;
  }

  .product-price__charts {
    grid-template-columns: 1fr;
  }

  .product-price__chart-card {
    max-width: 100%;
  }

  .product-price__offers-table {
    overflow-x: auto;
  }

  .product-price__history-cta {
    max-width: 100%;
  }
}

/* Best Offer CTA in history section */
.product-price__history-cta {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  padding: 0.75rem 1rem;
  background: rgba(var(--v-theme-primary), 0.1);
  border-radius: 16px;
  border: 1px solid rgba(var(--v-theme-primary), 0.2);
  text-decoration: none;
  color: inherit;
  transition:
    background 0.2s ease,
    box-shadow 0.2s ease,
    transform 0.2s ease;
  width: min(100%, 520px);
}

.product-price__history-cta:hover {
  background: rgba(var(--v-theme-primary), 0.16);
  box-shadow: 0 4px 16px rgba(var(--v-theme-primary), 0.18);
  transform: translateY(-2px);
}

.product-price__history-cta-icon {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  object-fit: contain;
  flex-shrink: 0;
}

.product-price__history-cta-info {
  display: flex;
  flex-direction: column;
  flex-grow: 1;
  min-width: 0;
}

.product-price__history-cta-price {
  font-size: 1.2rem;
  font-weight: 700;
  color: rgb(var(--v-theme-action-secondary));
}

.product-price__history-cta-condition {
  font-size: 0.75rem;
  color: rgba(var(--v-theme-text-secondary), 0.9);
}

/* Two history cards side by side: the price goes under the logo and the link icon, whole (GOU-5979). */
@container product-price-metrics (max-width: 239px) {
  .product-price__history-cta {
    flex-wrap: wrap;
    justify-content: space-between;
    gap: 0.5rem;
    padding: 0.5rem;
  }

  .product-price__history-cta-info {
    order: 1;
    flex-basis: 100%;
  }
}

.product-price__history-cta-mentions {
  margin-top: 0.5rem;
}

.product-price__foreign-merchant {
  display: flex;
  align-items: center;
  gap: 0.25rem;
  min-width: 10rem;
}

/* Wide enough for the time on one line; at 360 px the price stays in view beside it. */
.product-price__merchant {
  min-width: 10.5rem;
  margin-inline-start: 0.5rem;
  padding-block: 0.25rem;
}

.product-price__history-cta-merchant {
  font-size: 0.85rem;
  color: rgba(var(--v-theme-text-secondary), 0.9);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
