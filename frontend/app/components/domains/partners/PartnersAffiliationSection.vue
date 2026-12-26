<template>
  <section class="partners-affiliation" :aria-labelledby="headingId">
    <v-container class="partners-affiliation__container" max-width="xl">
      <header class="partners-affiliation__header d-flex flex-column gap-4">
        <div class="partners-affiliation__titles">
          <div class="d-flex flex-column gap-2">
            <h2
              :id="headingId"
              class="text-headline-small text-wrap font-weight-bold"
            >
              {{ title }}
            </h2>
            <p
              v-if="hasPartners"
              class="text-body-large text-text-neutral-secondary mb-0"
            >
              {{ subtitle }}
            </p>
          </div>
        </div>

        <v-text-field
          v-if="hasPartners"
          v-model="searchTerm"
          :label="searchLabel"
          :placeholder="searchPlaceholder"
          variant="outlined"
          color="primary"
          density="comfortable"
          hide-details
          prepend-inner-icon="mdi-magnify"
          class="mt-6 partners-affiliation__search"
          :aria-label="searchLabel"
        />
      </header>

      <div v-if="slides.length > 0" class="partners-affiliation__carousel">
        <v-carousel
          v-model="activeSlide"
          :items="slides"
          height="auto"
          :cycle="slides.length > 1"
          :show-arrows="slides.length > 1"
          :hide-delimiters="true"
          :hide-delimiter-background="true"
          :interval="12000"
          :pause-on-hover="true"
          :aria-label="carouselAriaLabel"
        >
          <v-carousel-item
            v-for="(slide, slideIndex) in slides"
            :key="`affiliation-slide-${slideIndex}`"
            eager
          >
            <div
              class="partners-affiliation__slide"
              :style="{ '--partners-affiliation-columns': columns }"
            >
              <article
                v-for="partner in slide"
                :key="partner.id ?? partner.name"
                class="partners-affiliation__card"
              >
                <div class="partners-affiliation__hover-wrapper">
                  <v-hover v-slot="{ isHovering, props: hoverProps }">
                    <v-card
                      v-bind="hoverProps"
                      :class="[
                        'partners-affiliation__card-surface',
                        {
                          'partners-affiliation__card-surface--compact':
                            compact,
                          'partners-affiliation__card-surface--linked':
                            partnerLink(partner),
                        },
                      ]"
                      :elevation="isHovering && partnerLink(partner) ? 6 : 1"
                      rounded="lg"
                      :href="partnerLink(partner)"
                      :target="partnerLink(partner) ? '_blank' : undefined"
                      :rel="
                        partnerLink(partner) ? 'noopener nofollow' : undefined
                      "
                      :aria-label="
                        partnerLink(partner)
                          ? linkAriaLabel(partner)
                          : undefined
                      "
                    >
                      <div class="partners-affiliation__card-media">
                        <v-img
                          :src="partner.logoUrl"
                          :alt="logoAlt(partner)"
                          :width="logoSize"
                          :height="logoSize"
                          class="partners-affiliation__logo"
                        />
                      </div>
                      <div class="partners-affiliation__card-content">
                        <h3
                          class="text-title-large font-weight-semibold mb-1 text-center"
                        >
                          <template
                            v-for="(part, index) in nameParts(partner)"
                            :key="index"
                            ><wbr v-if="index > 0" />{{ part }}</template
                          >
                        </h3>
                        <div
                          v-if="partnerLink(partner)"
                          class="partners-affiliation__cta"
                          aria-hidden="true"
                        >
                          {{ linkLabel }}
                          <v-icon
                            icon="mdi-open-in-new"
                            size="16"
                            class="ms-1"
                          />
                        </div>
                      </div>
                    </v-card>
                  </v-hover>
                </div>
              </article>
            </div>
          </v-carousel-item>
        </v-carousel>
      </div>

      <v-alert
        v-else
        type="info"
        variant="tonal"
        border="start"
        class="mt-8"
        :aria-live="'polite'"
      >
        {{ hasPartners ? emptyStateLabel : noPartnersLabel }}
      </v-alert>
    </v-container>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import { useDisplay } from 'vuetify'
import type { AffiliationPartnerDto } from '~~/shared/api-client'

const props = withDefaults(
  defineProps<{
    title: string
    subtitle: string
    partners: AffiliationPartnerDto[]
    searchLabel: string
    searchPlaceholder: string
    /** Shown when the search matches no partner. */
    emptyStateLabel: string
    /** Shown instead of the search and the list when there is no partner at all. */
    noPartnersLabel: string
    carouselAriaLabel: string
    linkLabel: string
    compact?: boolean
  }>(),
  {
    compact: false,
  }
)

const display = useDisplay()
const headingId = useId()
const searchTerm = ref('')
const activeSlide = ref(0)

const normalizedPartners = computed(() => props.partners ?? [])
const hasPartners = computed(() => normalizedPartners.value.length > 0)

const filteredPartners = computed(() => {
  const query = searchTerm.value.trim().toLowerCase()

  if (!query) {
    return normalizedPartners.value
  }

  return normalizedPartners.value.filter(partner =>
    (partner.name ?? '').toLowerCase().includes(query)
  )
})

// Single source of the grid: the CSS columns and the cards per slide follow the same Vuetify thresholds (GOU-5281).
const ROWS_PER_SLIDE = 2
const columns = computed(() => {
  if (display.xlAndUp.value) {
    return 7
  }

  if (display.lgAndUp.value) {
    return 6
  }

  if (display.mdAndUp.value) {
    return 4
  }

  if (display.smAndUp.value) {
    return 3
  }

  return 2
})

const slides = computed(() => {
  const chunkSize = columns.value * ROWS_PER_SLIDE
  const source = filteredPartners.value
  const chunks: AffiliationPartnerDto[][] = []

  for (let index = 0; index < source.length; index += chunkSize) {
    chunks.push(source.slice(index, index + chunkSize))
  }

  return chunks
})

watch(slides, () => {
  activeSlide.value = 0
})

const logoSize = computed(() => {
  if (props.compact) return display.smAndUp.value ? 64 : 48
  return display.smAndUp.value ? 96 : 80
})

const logoAlt = (partner: AffiliationPartnerDto) =>
  partner.name ? `${partner.name} logo` : ''

// A long domain name breaks before its extension (« morinfrance / .com ») rather than in the middle of it.
const nameParts = (partner: AffiliationPartnerDto) =>
  (partner.name ?? '').split(/(?=\.[a-z]+$)/i)

// Without affiliation link the card opens the partner site; without any URL it is not a link (GOU-5265).
const partnerLink = (partner: AffiliationPartnerDto) =>
  partner.affiliationLink || partner.portalUrl || undefined

const linkAriaLabel = (partner: AffiliationPartnerDto) => {
  const name = partner.name?.trim()

  return name ? `${props.linkLabel} – ${name}` : props.linkLabel
}
</script>

<style scoped lang="scss">
.partners-affiliation {
  color: rgb(var(--v-theme-text-neutral-strong));

  &__container {
    padding-inline: clamp(1.25rem, 3vw, 1.75rem);
  }

  &__header {
    max-width: 720px;
    margin: 0 auto 2rem;
    text-align: center;
  }

  &__titles {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
  }

  &__search {
    width: min(100%, 560px);
    margin: 0 auto;
  }

  &__carousel {
    position: relative;
  }

  // All slides share one grid cell, so the carousel keeps the height of the tallest one (GOU-5281). A hidden slide
  // stays laid out, but far enough outside the frame for its logos not to load.
  :deep(.v-window__container) {
    display: grid;
    grid-template-columns: minmax(0, 1fr);
  }

  :deep(.v-window-item) {
    display: block !important; // Over the inline `display: none` of `v-show`.
    grid-area: 1 / 1;
    position: relative;

    &:not(.v-window-item--active):not([class*='-transition-']) {
      visibility: hidden;
      transform: translateX(200%);
    }
  }

  &__slide {
    display: grid;
    gap: 1.5rem;
    align-items: stretch;
    grid-template-columns: repeat(
      var(--partners-affiliation-columns),
      minmax(0, 1fr)
    );
    // Room for the lifted card and its shadow.
    padding: 0.5rem 0.25rem;
  }

  &__card {
    display: flex;
    min-width: 0;
  }

  &__hover-wrapper {
    display: contents;
  }

  &__card-surface {
    background: rgba(var(--v-theme-surface-default), 0.94);
    border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.4);
    padding: 1.25rem 1rem;
    width: 100%;
    min-width: 0;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 0.75rem;
    transition:
      transform 200ms ease,
      box-shadow 200ms ease;
    color: inherit;
    text-decoration: none;

    &--compact {
      padding: 0.75rem 0.5rem;
      gap: 0.5rem;
    }

    &--linked {
      cursor: pointer;

      &:hover {
        transform: translateY(-4px);
      }
    }
  }

  &__card-media {
    display: flex;
    justify-content: center;
    align-items: center;
    width: 100%;
    min-height: 80px;

    .partners-affiliation__card-surface--compact & {
      min-height: 60px;
    }
  }

  &__logo {
    filter: drop-shadow(0 4px 8px rgba(0, 0, 0, 0.08));
    padding: 0.5rem;
  }

  &__card-content {
    display: flex;
    flex-direction: column;
    align-items: center;
    text-align: center;
    gap: 0.25rem;
    max-width: 100%;
    overflow-wrap: anywhere;
  }

  &__cta {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 0.25rem;
    text-transform: none;
    font-weight: 600;
    color: rgb(var(--v-theme-text-neutral-secondary));
  }
}
</style>
