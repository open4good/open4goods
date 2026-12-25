<template>
  <div class="question-tracking" data-test="question-tracking">
    <p
      class="d-sr-only"
      role="status"
      aria-live="polite"
      data-test="tracking-announcement"
    >
      {{ announcement }}
    </p>

    <v-alert
      v-if="failure === 'unknown'"
      type="warning"
      variant="tonal"
      data-test="tracking-unknown"
    >
      <strong>{{ t('questions.tracking.unknown.title') }}</strong>
      {{ t('questions.tracking.unknown.body') }}
      <template #append>
        <v-btn :to="hubPath" variant="text">{{
          t('questions.tracking.unknown.cta')
        }}</v-btn>
      </template>
    </v-alert>

    <v-alert
      v-else-if="failure === 'unavailable'"
      type="error"
      variant="tonal"
      data-test="tracking-unavailable"
    >
      {{ t('questions.tracking.unavailable') }}
      <template #append>
        <v-btn
          variant="text"
          data-test="tracking-retry"
          @click="$emit('retry')"
          >{{ t('questions.tracking.retry') }}</v-btn
        >
      </template>
    </v-alert>

    <v-alert
      v-else-if="failure === 'failed'"
      type="error"
      variant="tonal"
      data-test="tracking-failed"
    >
      <strong>{{ t('questions.tracking.failed.title') }}</strong>
      {{ t('questions.tracking.failed.body') }}
      <template #append>
        <v-btn :to="hubPath" variant="text">{{
          t('questions.tracking.failed.cta')
        }}</v-btn>
      </template>
    </v-alert>

    <template v-else>
      <v-alert
        v-if="failure === 'answer'"
        type="error"
        variant="tonal"
        class="mb-4"
        role="alert"
      >
        {{ t('questions.tracking.grill.error') }}
      </v-alert>

      <QuestionWaiting
        v-if="!tracking"
        :title="t('questions.tracking.loading')"
        :subtitle="t('questions.tracking.loadingSubtitle')"
      />

      <template v-else>
        <p
          v-if="tracking.reformulation"
          class="text-body-large mb-4"
          data-test="tracking-reformulation"
        >
          <strong>{{ t('questions.tracking.reformulation') }}</strong>
          {{ tracking.reformulation }}
        </p>

        <QuestionWaiting
          v-if="tracking.status === 'submitted'"
          :title="t('questions.tracking.grillWait.title')"
          :subtitle="t('questions.tracking.grillWait.subtitle')"
          :messages="[
            t('questions.tracking.grillWait.m1'),
            t('questions.tracking.grillWait.m2'),
            t('questions.tracking.grillWait.m3'),
          ]"
        />

        <QuestionGrillForm
          v-else-if="tracking.status === 'grill_ready'"
          ref="grillForm"
          :questions="tracking.grill ?? []"
          :submitting="answering"
          @submit="$emit('answer', $event)"
        />

        <QuestionWaiting
          v-else-if="
            tracking.status === 'grill_answered' ||
            tracking.status === 'generating'
          "
          icon="mdi-text-box-edit-outline"
          :title="t('questions.tracking.articleWait.title')"
          :subtitle="t('questions.tracking.articleWait.subtitle')"
          :messages="[
            t('questions.tracking.articleWait.m1'),
            t('questions.tracking.articleWait.m2'),
            t('questions.tracking.articleWait.m3'),
          ]"
        />

        <v-alert
          v-else-if="tracking.status === 'awaiting_review'"
          type="info"
          variant="tonal"
          icon="mdi-account-check-outline"
          data-test="tracking-review"
        >
          <strong>{{ t('questions.tracking.review.title') }}</strong>
          {{ t('questions.tracking.review.body') }}
        </v-alert>

        <v-alert
          v-else-if="tracking.status === 'published'"
          type="success"
          variant="tonal"
          data-test="tracking-published"
        >
          <strong>{{ t('questions.tracking.published.title') }}</strong>
          <template #append>
            <v-btn
              :to="publishedPath"
              color="state-success-bg"
              variant="flat"
              data-test="tracking-published-link"
            >
              {{ t('questions.tracking.published.cta') }}
            </v-btn>
          </template>
        </v-alert>

        <v-alert
          v-else-if="tracking.status === 'rejected'"
          type="warning"
          variant="tonal"
          data-test="tracking-rejected"
        >
          <strong>{{ t('questions.tracking.rejected.title') }}</strong>
          <span v-if="tracking.rejectionReason">
            {{ tracking.rejectionReason }}</span
          >
        </v-alert>

        <v-alert
          v-else-if="tracking.status === 'expired'"
          type="warning"
          variant="tonal"
          data-test="tracking-expired"
        >
          {{ t('questions.tracking.expired') }}
        </v-alert>
      </template>
    </template>
  </div>
</template>

<script setup lang="ts">
import type { GrillAnswerDto, QuestionTrackingDto } from '~~/shared/api-client'
import type { TrackingFailure } from '~/composables/questions/useQuestionTracking'
import { buildQuestionHubPath } from '~~/shared/utils/question-article'

const props = defineProps<{
  tracking: QuestionTrackingDto | null
  failure: TrackingFailure | null
  answering: boolean
  publishedPath: string
}>()

defineEmits<{
  (event: 'answer', answers: GrillAnswerDto[]): void
  (event: 'retry'): void
}>()

const { t, locale } = useI18n()
const hubPath = computed(() => buildQuestionHubPath(locale.value))

// Announced only when the status changes, never on each poll.
const announcement = computed(() => {
  const status = props.tracking?.status
  return status ? t(`questions.tracking.announce.${status}`) : ''
})

const grillForm = ref<{ focusTitle: () => void } | null>(null)
watch(
  () => props.tracking?.status,
  async status => {
    if (status === 'grill_ready') {
      await nextTick()
      grillForm.value?.focusTitle()
    }
  },
  { immediate: true, flush: 'post' }
)
</script>
