<template>
  <v-card
    v-if="items.length"
    tag="section"
    variant="outlined"
    rounded="lg"
    class="brand-recalls"
    aria-labelledby="brand-recalls-title"
    data-test="brand-recalls"
  >
    <v-card-item>
      <h2 id="brand-recalls-title" class="text-title-large">
        {{ t('brands.recalls.title') }}
      </h2>
      <p class="brand-recalls__notice" data-test="brand-recalls-notice">
        {{ t('brands.recalls.notice') }}
      </p>
    </v-card-item>

    <v-card-text>
      <p
        v-if="truncated"
        class="brand-recalls__total"
        data-test="brand-recalls-total"
      >
        {{
          t(
            'brands.recalls.total',
            { shown: items.length, total: recallCount },
            items.length
          )
        }}
      </p>
      <ul class="brand-recalls__list">
        <li
          v-for="recall in items"
          :key="recall.key"
          class="brand-recalls__item"
          data-test="brand-recall"
        >
          <time
            v-if="recall.date"
            :datetime="recall.date.iso"
            class="brand-recalls__date"
            data-test="brand-recall-date"
            >{{ recall.date.label }}</time
          >
          <span class="brand-recalls__product" data-test="brand-recall-product">
            {{ recall.productLabel }}
          </span>
          <span class="brand-recalls__source">
            {{ t('brands.recalls.source', { source: recall.sourceLabel }) }}
            ·
            <a
              :href="recall.url"
              target="_blank"
              rel="noopener"
              class="brand-recalls__link"
              data-test="brand-recall-link"
              >{{ t('brands.recalls.link', { source: recall.sourceLabel }) }}</a
            >
          </span>
        </li>
      </ul>
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import {
  type BrandSourceDate,
  toBrandSourceDate,
} from '~/utils/_brand-source-date'
import { toExternalHttpUrl } from '~/utils/_external-url'
import {
  type BrandRecallDto,
  BrandRecallDtoSourceEnum,
} from '~~/shared/api-client'

const props = defineProps<{
  recalls: BrandRecallDto[]
  recallCount?: number
}>()

const { t, locale } = useI18n()

const SOURCE_KEYS: Record<BrandRecallDtoSourceEnum, string> = {
  [BrandRecallDtoSourceEnum.Rappelconso]: 'brands.recalls.sources.rappelconso',
  [BrandRecallDtoSourceEnum.SafetyGate]: 'brands.recalls.sources.safetyGate',
}

interface DisplayedRecall {
  key: string
  date: BrandSourceDate | null
  productLabel: string
  sourceLabel: string
  url: string
}

// A recall without known source or without http(s) official page shows nothing.
const items = computed<DisplayedRecall[]>(() =>
  props.recalls.flatMap((recall, index) => {
    const sourceKey = recall.source ? SOURCE_KEYS[recall.source] : undefined
    const url = toExternalHttpUrl(recall.url)
    if (!sourceKey || !url) {
      return []
    }
    return [
      {
        key: `${recall.source}-${recall.reference ?? index}`,
        date: toBrandSourceDate(recall.date, locale.value),
        productLabel: recall.productLabel ?? '',
        sourceLabel: t(sourceKey),
        url,
      },
    ]
  })
)

const truncated = computed(
  () =>
    typeof props.recallCount === 'number' &&
    props.recallCount > items.value.length
)
</script>

<style scoped lang="sass">
.brand-recalls
  &__notice,
  &__total
    margin: 4px 0 0
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__total
    margin: 0 0 12px

  &__list
    display: grid
    gap: 12px
    margin: 0
    padding: 0
    list-style: none

  &__item
    display: grid
    gap: 2px
    color: rgb(var(--v-theme-text-neutral-strong))

  &__date
    font-size: 0.875rem
    font-weight: 400

  &__source
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__link
    color: rgb(var(--v-theme-primary))
    text-decoration: underline
</style>
