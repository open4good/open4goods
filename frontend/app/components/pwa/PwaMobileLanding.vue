<template>
  <div class="pwa-landing">
    <v-container class="py-6" fluid>
      <v-row class="justify-center">
        <v-col cols="12" md="10" lg="8">
          <v-sheet
            class="pwa-landing__hero"
            :class="{ 'pwa-landing__hero--gradient': designV1Enabled }"
            :color="designV1Enabled ? undefined : 'surface-primary-080'"
            rounded="xl"
            elevation="0"
            :border="!designV1Enabled"
            data-testid="pwa-landing-hero"
          >
            <div class="pwa-landing__hero-content">
              <h1 class="pwa-landing__title">
                {{ t('home.hero.title') }}
              </h1>
              <p class="pwa-landing__subtitle">
                {{ t('pwa.landing.hero.subtitle') }}
              </p>

              <v-card
                class="pwa-landing__search"
                variant="elevated"
                rounded="lg"
              >
                <v-card-title class="text-title-large font-weight-bold pb-1">
                  {{ t('pwa.landing.search.title') }}
                </v-card-title>
                <v-card-text class="pt-0">
                  <SearchSuggestField
                    :model-value="searchQuery"
                    :label="t('pwa.landing.search.label')"
                    :placeholder="t('pwa.landing.search.placeholder')"
                    :aria-label="t('pwa.landing.search.ariaLabel')"
                    :min-chars="minSuggestionQueryLength"
                    :scan-mobile="false"
                    density="comfortable"
                    variant="outlined"
                    color="primary"
                    class="mb-3"
                    data-testid="pwa-search-input"
                    @update:model-value="$emit('update:searchQuery', $event)"
                    @submit="$emit('submit')"
                    @select-category="$emit('select-category', $event)"
                    @select-product="$emit('select-product', $event)"
                  />
                  <v-btn
                    block
                    color="secondary"
                    variant="flat"
                    size="large"
                    class="font-weight-bold"
                    prepend-icon="mdi-arrow-right"
                    data-testid="pwa-search-submit"
                    @click="$emit('submit')"
                  >
                    {{ t('pwa.landing.search.cta') }}
                  </v-btn>
                  <v-btn
                    block
                    color="action-secondary"
                    :variant="designV1Enabled ? 'outlined' : 'tonal'"
                    size="large"
                    class="font-weight-bold mt-3"
                    prepend-icon="mdi-creation"
                    data-testid="pwa-open-wizard"
                    @click="isWizardOpen = true"
                  >
                    {{ t('pwa.landing.actions.wizard.title') }}
                  </v-btn>
                </v-card-text>
              </v-card>

              <CategoryBadgesRow
                :categories="verticals"
                :mobile="true"
                class="mt-4"
              />
            </div>
          </v-sheet>
        </v-col>
      </v-row>

      <v-sheet
        class="pwa-landing__action-bar mt-4"
        rounded="xl"
        border
        color="surface-default"
      >
        <v-row class="ma-0" no-gutters>
          <v-col
            v-for="action in quickActions"
            :key="action.key"
            cols="4"
            class="pwa-landing__action-item"
          >
            <v-btn
              variant="text"
              block
              class="pwa-landing__action-button"
              :data-testid="`pwa-quick-action-${action.key}`"
              @click="action.onClick()"
            >
              <span class="pwa-landing__action-content">
                <v-icon
                  :icon="action.icon"
                  color="accent-primary-highlight"
                  size="24"
                />
                <span class="pwa-landing__action-label">{{
                  action.title
                }}</span>
              </span>
            </v-btn>
          </v-col>
        </v-row>
      </v-sheet>
    </v-container>

    <ClientOnly>
      <v-dialog
        v-model="isScannerOpen"
        max-width="520"
        transition="dialog-bottom-transition"
      >
        <v-card rounded="xl" class="pwa-landing__dialog-card">
          <v-card-title class="d-flex align-center justify-space-between">
            <span class="text-title-large font-weight-bold">
              {{ t('pwa.landing.actions.scan.title') }}
            </span>
            <v-btn
              icon="mdi-close"
              variant="text"
              @click="isScannerOpen = false"
            />
          </v-card-title>
          <v-card-text>
            <p class="text-body-medium text-text-neutral-secondary mb-3">
              {{ t('pwa.landing.actions.scan.helper') }}
            </p>
            <PwaBarcodeScanner
              :active="isScannerOpen"
              :loading-label="t('pwa.landing.actions.scan.loading')"
              :error-label="t('pwa.landing.actions.scan.error')"
              @decode="handleScanDecode"
              @error="handleScannerError"
            />
          </v-card-text>
        </v-card>
      </v-dialog>

      <v-dialog
        v-model="isWizardOpen"
        max-width="640"
        :fullscreen="display.smAndDown.value"
      >
        <v-card rounded="xl" class="pwa-landing__dialog-card">
          <v-card-title class="d-flex align-center justify-space-between">
            <span class="text-title-large font-weight-bold">
              {{ t('pwa.landing.actions.wizard.title') }}
            </span>
            <v-btn
              icon="mdi-close"
              variant="text"
              @click="isWizardOpen = false"
            />
          </v-card-title>
          <v-card-text class="pt-0">
            <NudgeToolWizard
              :verticals="verticals"
              @navigate="handleWizardNavigate"
            />
          </v-card-text>
        </v-card>
      </v-dialog>
    </ClientOnly>

    <v-snackbar v-model="scannerError" color="state-error-bg" timeout="3000">
      {{ scannerErrorMessage }}
    </v-snackbar>
  </div>
</template>

<script setup lang="ts">
import type { DeepReadonly } from 'vue'
import type { VerticalConfigDto } from '~~/shared/api-client'
import SearchSuggestField from '~/components/search/SearchSuggestField.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import NudgeToolWizard from '~/components/nudge-tool/NudgeToolWizard.vue'
import CategoryBadgesRow from '~/components/shared/navigation/CategoryBadgesRow.vue'
import PwaBarcodeScanner from './PwaBarcodeScanner.vue'
import { useDisplay } from 'vuetify'
import { computed, ref } from 'vue'

interface Props {
  verticals?: readonly DeepReadonly<VerticalConfigDto>[]
  searchQuery?: string
  minSuggestionQueryLength?: number
}

const props = withDefaults(defineProps<Props>(), {
  verticals: () => [],
  searchQuery: '',
  minSuggestionQueryLength: 2,
})

const emit = defineEmits<{
  'update:searchQuery': [value: string]
  submit: []
  'select-category': [payload: CategorySuggestionItem]
  'select-product': [payload: ProductSuggestionItem]
}>()

const { t } = useI18n()
// DA v1 only (designV1Enabled): role colours that differ from today's, flag off renders as before.
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true
const display = useDisplay()

const isScannerOpen = ref(false)
const isWizardOpen = ref(false)
const scannerError = ref(false)
const scannerErrorMessage = ref('')

const quickActions = computed(() => [
  {
    key: 'scan',
    icon: 'mdi-barcode-scan',
    title: t('pwa.landing.actions.scan.title'),
    onClick: () => (isScannerOpen.value = true),
  },
  {
    key: 'wizard',
    icon: 'mdi-creation',
    title: t('pwa.landing.actions.wizard.title'),
    onClick: () => (isWizardOpen.value = true),
  },
  {
    key: 'search',
    icon: 'mdi-magnify',
    title: t('pwa.landing.actions.search.title'),
    onClick: () => emit('submit'),
  },
])

const handleScanDecode = (value: string) => {
  isScannerOpen.value = false
  emit('update:searchQuery', value)
  emit('submit')
}

const handleScannerError = (message: string) => {
  scannerErrorMessage.value = message
  scannerError.value = true
}

const handleWizardNavigate = () => {
  isWizardOpen.value = false
}

const verticals = computed(() => props.verticals)
</script>

<style scoped lang="sass">
.pwa-landing
  // Its background runs under the rounded corners of the app bar; the padding gives the content back its place.
  margin-top: calc(-1 * var(--app-bar-radius))
  padding-top: var(--app-bar-radius)
  padding-bottom: calc(env(safe-area-inset-bottom) + 88px)
  background: linear-gradient(135deg, rgba(var(--v-theme-surface-primary-100), 0.8), rgba(var(--v-theme-surface-default), 0.9))

.pwa-landing__hero
  padding: clamp(1.5rem, 4vw, 2rem)
  background: radial-gradient(circle at 20% 20%, rgba(var(--v-theme-hero-gradient-start), 0.08), transparent 35%), radial-gradient(circle at 80% 30%, rgba(var(--v-theme-hero-gradient-mid), 0.08), transparent 40%), rgba(var(--v-theme-surface-default), 0.85)
  backdrop-filter: blur(8px)

.pwa-landing__hero-content
  display: flex
  flex-direction: column
  gap: 0.85rem

.pwa-landing__title
  font-size: clamp(1.35rem, 5vw, 1.85rem)
  font-weight: 700
  margin: 0
  color: rgb(var(--v-theme-text-neutral-strong))

.pwa-landing__subtitle
  margin: 0
  color: rgb(var(--v-theme-text-neutral-secondary))
  font-size: 1rem

.pwa-landing__search
  background: rgb(var(--v-theme-surface-default))

// DA v1 (choice 1 A, docs/design/couleurs.md § 4.1): the mobile home hero takes the gradient of the desktop hero
// (`.home-hero--gradient`, same tokens as `.page-banner--gradient`), without photo. Texts take `text.on-gradient`;
// the search card and the chips an opaque `surface.card` with a 1 px `text.on-gradient` outline, chip text `text.primary`
// (§ 4.2, as in the desktop hero; GOU-4136).
.pwa-landing__hero--gradient
  background: linear-gradient(120deg, rgb(var(--v-theme-gradient-start)), rgb(var(--v-theme-gradient-end)))
  backdrop-filter: none

  .pwa-landing__title,
  .pwa-landing__subtitle
    color: rgb(var(--v-theme-text-on-gradient))

  .pwa-landing__search
    background: rgb(var(--v-theme-surface-card))
    border: 1px solid rgb(var(--v-theme-text-on-gradient))

  :deep(.category-badges-row__chip)
    background: rgb(var(--v-theme-surface-card)) !important
    border-color: rgb(var(--v-theme-text-on-gradient)) !important
    color: rgb(var(--v-theme-text-primary)) !important

  :deep(.category-badges-row__chip:focus-visible)
    outline: 2px solid rgb(var(--v-theme-text-on-gradient))
    outline-offset: 2px

.pwa-landing__dialog-card
  background: rgb(var(--v-theme-surface-default))

.pwa-landing__action-bar
  position: sticky
  bottom: calc(env(safe-area-inset-bottom) + 12px)
  z-index: 5
  background: rgba(var(--v-theme-surface-default), 0.95)
  backdrop-filter: blur(12px)
  box-shadow: 0 -10px 32px rgba(var(--v-theme-shadow-primary-600), 0.12)

.pwa-landing__action-item
  display: flex
  justify-content: center

.pwa-landing__action-button
  min-height: 78px
  border-radius: 0

.pwa-landing__action-content
  display: flex
  flex-direction: column
  align-items: center
  justify-content: center
  gap: 0.3rem
  width: 100%

.pwa-landing__action-label
  color: rgb(var(--v-theme-text-neutral-secondary))
  font-size: 0.78rem
  font-weight: 600
  line-height: 1
  text-transform: uppercase

@media (min-width: 960px)
  .pwa-landing
    max-width: 1200px
    margin: 0 auto

  .pwa-landing__title
    font-size: 2rem
</style>
