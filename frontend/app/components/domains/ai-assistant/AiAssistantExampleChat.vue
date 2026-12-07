<script setup lang="ts">
import { mdiAccountOutline, mdiRobotOutline } from '@mdi/js'

/**
 * Static, clearly labelled example of a conversation with an assistant that
 * uses the Nudger MCP server. Products and figures are fictitious placeholders:
 * no real product is credited with an invented score.
 */
const ANSWER_PICK_KEYS = ['first', 'second'] as const

const { t } = useI18n()
</script>

<template>
  <v-card
    tag="figure"
    class="ai-example-chat"
    variant="outlined"
    rounded="xl"
    data-testid="ai-example-chat"
  >
    <v-card-text class="ai-example-chat__body">
      <v-chip
        class="ai-example-chat__badge"
        size="small"
        color="secondary"
        variant="tonal"
        label
      >
        {{ t('aiAssistantPage.example.badge') }}
      </v-chip>

      <div class="ai-example-chat__message ai-example-chat__message--user">
        <v-avatar size="32" color="secondary" variant="tonal">
          <v-icon :icon="mdiAccountOutline" size="18" aria-hidden="true" />
        </v-avatar>
        <v-card
          class="ai-example-chat__bubble"
          color="secondary"
          variant="tonal"
          rounded="lg"
        >
          <v-card-text>
            <span class="ai-example-chat__author">
              {{ t('aiAssistantPage.example.userLabel') }}
            </span>
            <p class="mb-0">{{ t('aiAssistantPage.example.question') }}</p>
          </v-card-text>
        </v-card>
      </div>

      <div class="ai-example-chat__message">
        <v-avatar size="32" color="primary" variant="tonal">
          <v-icon :icon="mdiRobotOutline" size="18" aria-hidden="true" />
        </v-avatar>
        <v-card class="ai-example-chat__bubble" variant="outlined" rounded="lg">
          <v-card-text>
            <span class="ai-example-chat__author">
              {{ t('aiAssistantPage.example.assistantLabel') }}
            </span>
            <p>{{ t('aiAssistantPage.example.answer.intro') }}</p>
            <ol class="ai-example-chat__picks">
              <li v-for="key in ANSWER_PICK_KEYS" :key="key">
                {{ t(`aiAssistantPage.example.answer.picks.${key}`) }}
              </li>
            </ol>
            <p>{{ t('aiAssistantPage.example.answer.used') }}</p>
            <p
              class="mb-0 text-medium-emphasis"
              data-testid="ai-example-chat-disclosure"
            >
              {{ t('aiAssistantPage.example.answer.disclosure') }}
            </p>
          </v-card-text>
        </v-card>
      </div>

      <figcaption class="text-body-small text-medium-emphasis">
        {{ t('aiAssistantPage.example.caption') }}
      </figcaption>
    </v-card-text>
  </v-card>
</template>

<style scoped lang="sass">
.ai-example-chat
  margin: 0

.ai-example-chat__body
  display: flex
  flex-direction: column
  gap: 16px

.ai-example-chat__badge
  align-self: flex-start

.ai-example-chat__message
  display: flex
  align-items: flex-start
  gap: 8px

.ai-example-chat__message--user
  flex-direction: row-reverse

.ai-example-chat__bubble
  max-width: min(100%, 640px)
  line-height: 1.6

  .v-card-text
    color: rgb(var(--v-theme-on-surface))

  p
    margin-bottom: 8px

.ai-example-chat__author
  display: block
  margin-bottom: 4px
  font-size: 0.75rem
  font-weight: 600
  opacity: 0.8

.ai-example-chat__picks
  margin-bottom: 8px
  padding-left: 1.25rem

  li + li
    margin-top: 4px
</style>
