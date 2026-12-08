<template>
  <v-card
    v-if="companies.length"
    tag="section"
    variant="outlined"
    rounded="lg"
    class="brand-commitments"
    aria-labelledby="brand-commitments-title"
    data-test="brand-commitments"
  >
    <v-card-item>
      <h2 id="brand-commitments-title" class="text-title-large">
        {{ t('brands.commitments.title') }}
      </h2>
      <p class="brand-commitments__notice" data-test="brand-commitments-notice">
        {{ t('brands.commitments.notice') }}
      </p>
    </v-card-item>

    <v-card-text>
      <section
        v-for="company in companies"
        :key="company.key"
        class="brand-commitments__company"
        data-test="brand-commitment-company"
      >
        <h3 class="text-title-large font-weight-semibold">
          {{ company.name ?? t('brands.page.unknownCompany') }}
        </h3>
        <ul class="brand-commitments__list">
          <li
            v-for="commitment in company.commitments"
            :key="commitment.type"
            class="brand-commitments__item"
            data-test="brand-commitment"
          >
            <span class="brand-commitments__type">{{
              t(`brands.commitments.types.${commitment.type}`)
            }}</span>
            <v-chip
              size="small"
              variant="outlined"
              label
              data-test="brand-commitment-value"
              >{{ valueLabel(commitment.value) }}</v-chip
            >
            <span
              v-if="commitment.detail"
              class="brand-commitments__detail"
              data-test="brand-commitment-detail"
              >{{
                t('brands.commitments.detail', { detail: commitment.detail })
              }}</span
            >
            <span class="brand-commitments__source">
              <a
                :href="commitment.url"
                target="_blank"
                rel="noopener"
                class="brand-commitments__link"
                data-test="brand-commitment-source"
                >{{
                  t('brands.commitments.sourceLink', {
                    type: t(`brands.commitments.sources.${commitment.type}`),
                  })
                }}</a
              >
              <template v-if="commitment.retrievedAt">
                ·
                {{ t('brands.commitments.retrievedAt') }}
                <time
                  :datetime="commitment.retrievedAt.iso"
                  data-test="brand-commitment-date"
                  >{{ commitment.retrievedAt.label }}</time
                >
              </template>
            </span>
          </li>
        </ul>
      </section>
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
  type BrandCommitmentDto,
  BrandCommitmentDtoTypeEnum,
} from '~~/shared/api-client'

const props = defineProps<{
  commitments: BrandCommitmentDto[]
}>()

const { t, locale } = useI18n()

const KNOWN_TYPES = new Set<string>(Object.values(BrandCommitmentDtoTypeEnum))

interface DisplayedCommitment {
  type: BrandCommitmentDtoTypeEnum
  value: boolean | null
  detail: string | null
  url: string
  retrievedAt: BrandSourceDate | null
}

interface DisplayedCompany {
  key: string
  name: string | null
  commitments: DisplayedCommitment[]
}

const valueLabel = (value: boolean | null): string =>
  value === true
    ? t('brands.commitments.yes')
    : value === false
      ? t('brands.commitments.no')
      : t('brands.commitments.notStated')

// One group per company, in the order of front-api (manufacturer before group).
// An unknown type or a commitment without http(s) source shows nothing.
const companies = computed<DisplayedCompany[]>(() => {
  const groups = new Map<string, DisplayedCompany>()
  for (const commitment of props.commitments) {
    const type = commitment.type
    const url = toExternalHttpUrl(commitment.url)
    if (!type || !KNOWN_TYPES.has(type) || !url) {
      continue
    }
    const key = commitment.companyId ?? commitment.companyName ?? ''
    let group = groups.get(key)
    if (!group) {
      group = { key, name: commitment.companyName ?? null, commitments: [] }
      groups.set(key, group)
    }
    group.commitments.push({
      type,
      value: commitment.value ?? null,
      detail: commitment.detail?.trim() || null,
      url,
      retrievedAt: toBrandSourceDate(commitment.retrievedAt, locale.value),
    })
  }
  return [...groups.values()]
})
</script>

<style scoped lang="sass">
.brand-commitments
  &__notice
    margin: 4px 0 0
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__company + &__company
    margin-top: 16px

  &__list
    display: grid
    gap: 12px
    margin: 8px 0 0
    padding: 0
    list-style: none

  &__item
    display: flex
    flex-wrap: wrap
    align-items: center
    gap: 4px 12px
    color: rgb(var(--v-theme-text-neutral-strong))

  &__type
    font-weight: 600

  &__source
    flex-basis: 100%
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__link
    color: rgb(var(--v-theme-primary))
    text-decoration: underline
</style>
