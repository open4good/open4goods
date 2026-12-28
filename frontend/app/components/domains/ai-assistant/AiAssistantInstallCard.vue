<script setup lang="ts">
import {
  mdiInformationOutline,
  mdiLightningBoltOutline,
  mdiOpenInNew,
} from '@mdi/js'
import { computed } from 'vue'

import AiAssistantCopyField from './AiAssistantCopyField.vue'
import type { AiAssistantClient } from '~/utils/ai-assistant-clients'

/**
 * Install instructions of one AI client: its own MCP URL (with the client
 * slug), short steps, an optional command or config snippet and a link to the
 * vendor documentation the steps were checked against. A client whose vendor
 * directory lists Nudger shows that link first.
 */
const props = defineProps<{
  client: AiAssistantClient
  /** MCP endpoint carrying `?client=<slug>` */
  installUrl: string
}>()

const { t } = useI18n()

const prefix = computed(
  () => `aiAssistantPage.install.clients.${props.client.id}`
)
const snippets = computed(() =>
  (props.client.snippets ?? []).map(snippet => ({
    label: snippet.label,
    value: snippet.build(props.installUrl),
  }))
)
const deeplink = computed(() => props.client.deeplink?.(props.installUrl))
// An https wrapper (vscode.dev redirect) opens in a new tab, an app protocol
// link (cursor://) is handed to the installed application.
const deeplinkTarget = computed(() =>
  deeplink.value?.startsWith('https:') ? '_blank' : undefined
)
</script>

<template>
  <v-card
    :id="`installer-${client.id}`"
    class="ai-install-card"
    variant="outlined"
    rounded="lg"
    :data-testid="`ai-install-card-${client.id}`"
  >
    <v-card-item>
      <v-card-title tag="h3" class="ai-install-card__title">
        {{ t(`${prefix}.name`) }}
      </v-card-title>
      <v-card-subtitle class="ai-install-card__surface">
        {{ t(`${prefix}.surface`) }}
      </v-card-subtitle>
    </v-card-item>

    <v-card-text class="ai-install-card__body">
      <template v-if="client.directoryUrl">
        <v-btn
          class="ai-install-card__directory"
          :href="client.directoryUrl"
          target="_blank"
          rel="noopener"
          color="primary"
          variant="flat"
          :append-icon="mdiOpenInNew"
          data-testid="ai-install-directory"
        >
          {{ t(`${prefix}.directory`) }}
        </v-btn>

        <h4 class="ai-install-card__method">
          {{ t(`${prefix}.customMethod`) }}
        </h4>
      </template>

      <p v-if="client.hasPlanNote" class="ai-install-card__plan">
        <v-icon
          :icon="mdiInformationOutline"
          size="18"
          class="me-1"
          aria-hidden="true"
        />
        {{ t(`${prefix}.plan`) }}
      </p>

      <ol class="ai-install-card__steps">
        <li v-for="step in client.stepKeys" :key="step">
          {{ t(`${prefix}.steps.${step}`) }}
        </li>
      </ol>

      <AiAssistantCopyField
        :value="installUrl"
        :label="t('aiAssistantPage.install.urlLabel')"
      />

      <AiAssistantCopyField
        v-for="snippet in snippets"
        :key="snippet.label"
        :value="snippet.value"
        :label="t(`aiAssistantPage.install.snippetLabels.${snippet.label}`)"
      />

      <v-btn
        v-if="deeplink"
        class="ai-install-card__deeplink"
        :href="deeplink"
        :target="deeplinkTarget"
        :rel="deeplinkTarget ? 'noopener' : undefined"
        color="primary"
        variant="flat"
        :prepend-icon="mdiLightningBoltOutline"
        data-testid="ai-install-deeplink"
      >
        {{ t(`${prefix}.deeplink`) }}
      </v-btn>
    </v-card-text>

    <v-card-actions class="ai-install-card__actions">
      <v-btn
        :href="client.docsUrl"
        target="_blank"
        rel="noopener"
        variant="text"
        size="small"
        :append-icon="mdiOpenInNew"
      >
        {{ t('aiAssistantPage.install.docsLink') }}
      </v-btn>
    </v-card-actions>
  </v-card>
</template>

<style scoped lang="sass">
.ai-install-card
  display: flex
  flex-direction: column
  height: 100%

.ai-install-card__title
  font-size: 1.125rem
  font-weight: 700
  white-space: normal

.ai-install-card__surface
  white-space: normal

.ai-install-card__body
  display: flex
  flex: 1 1 auto
  flex-direction: column
  gap: 12px

.ai-install-card__plan
  display: flex
  align-items: flex-start
  margin: 0
  font-size: 0.875rem

.ai-install-card__steps
  margin: 0
  padding-left: 1.25rem
  line-height: 1.6

  li + li
    margin-top: 4px

.ai-install-card__method
  margin: 0
  font-size: var(--font-size-body)
  font-weight: 600

.ai-install-card__directory,
.ai-install-card__deeplink
  align-self: flex-start
  text-transform: none

// The German label is wider than the card on a phone: it wraps.
.ai-install-card__directory
  max-width: 100%
  height: auto
  min-height: 36px

  :deep(.v-btn__content)
    white-space: normal

.ai-install-card__actions
  padding: 0 8px 8px
</style>
