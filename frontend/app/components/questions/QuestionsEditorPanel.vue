<script setup lang="ts">
/**
 * Editor panel of visitor questions (ADR 0023, section 8): the list of pages
 * to validate, a faithful preview and three actions, approve, reject with a
 * reason and regenerate with a note. No inline editing in version 1.
 */
const { t, locale } = useI18n()
const {
  items,
  selected,
  loading,
  busy,
  error,
  loadPending,
  open,
  approve,
  reject,
  regenerate,
  retry,
  statusFilter,
} = useQuestionsEditor()

const onFilter = async () => {
  selected.value = null
  await loadPending()
}

const onRetry = async () => {
  if (selected.value?.id) await retry(selected.value.id)
}

type PendingAction = 'reject' | 'regenerate'
const pendingAction = ref<PendingAction | null>(null)
const text = ref('')

const dialogOpen = computed({
  get: () => pendingAction.value !== null,
  set: value => {
    if (!value) pendingAction.value = null
  },
})

const startAction = (action: PendingAction) => {
  text.value = ''
  pendingAction.value = action
}

const submitAction = async () => {
  const id = selected.value?.id
  const value = text.value.trim()
  if (!id || !value || !pendingAction.value) return
  const done =
    pendingAction.value === 'reject'
      ? await reject(id, value)
      : await regenerate(id, value)
  if (done) pendingAction.value = null
}

const onApprove = async () => {
  if (selected.value?.id) await approve(selected.value.id)
}

const formatDate = (value?: number) =>
  value
    ? new Intl.DateTimeFormat(locale.value, {
        dateStyle: 'medium',
        timeStyle: 'short',
        timeZone: 'Europe/Paris',
      }).format(new Date(value))
    : ''

onMounted(loadPending)
</script>

<template>
  <div data-test="questions-editor">
    <v-alert v-if="error" type="error" variant="tonal" class="mb-4">
      {{ error }}
    </v-alert>

    <v-btn-toggle
      v-model="statusFilter"
      mandatory
      density="compact"
      variant="outlined"
      class="mb-4"
      data-test="status-filter"
      @update:model-value="onFilter"
    >
      <v-btn value="awaiting_review" data-test="filter-awaiting">{{
        t('adminQuestions.filterAwaiting')
      }}</v-btn>
      <v-btn value="failed" data-test="filter-failed">{{
        t('adminQuestions.filterFailed')
      }}</v-btn>
    </v-btn-toggle>

    <v-progress-linear v-if="loading" indeterminate class="mb-4" />

    <v-row>
      <v-col cols="12" md="5">
        <v-empty-state
          v-if="!loading && !items.length"
          icon="mdi-check-all"
          :headline="t('adminQuestions.empty')"
        />
        <v-list v-else lines="three" data-test="questions-list">
          <v-list-item
            v-for="item in items"
            :key="item.id"
            :active="selected?.id === item.id"
            :data-test="`question-${item.id}`"
            @click="open(item.id ?? '')"
          >
            <v-list-item-title class="text-wrap">
              {{ item.question }}
            </v-list-item-title>
            <v-list-item-subtitle class="text-wrap">
              {{ item.reformulation }}
            </v-list-item-subtitle>
            <div class="text-body-small text-medium-emphasis">
              {{ item.verticalId }} · {{ formatDate(item.createdAt) }}
            </div>
            <div
              v-if="item.status === 'failed'"
              class="text-body-small text-error"
              :data-test="`failed-${item.id}`"
            >
              {{ t('adminQuestions.failedBadge', { n: item.runAttempt ?? 0 }) }}
            </div>
          </v-list-item>
        </v-list>
      </v-col>

      <v-col v-if="selected" cols="12" md="7">
        <v-card variant="outlined" class="pa-4" data-test="question-detail">
          <p class="text-label-large">{{ t('adminQuestions.original') }}</p>
          <p class="mb-4">{{ selected.question }}</p>
          <p v-if="selected.regenerationNote" class="text-body-small mb-2">
            {{
              t('adminQuestions.lastNote', { note: selected.regenerationNote })
            }}
          </p>

          <v-alert
            v-if="selected.status === 'failed'"
            type="error"
            variant="tonal"
            class="mb-4"
            data-test="failure"
          >
            <p class="font-weight-semibold">
              {{ t('adminQuestions.failureTitle') }}
            </p>
            <p class="text-body-medium">{{ selected.failureReason }}</p>
            <p class="text-body-small">
              {{
                t('adminQuestions.attempts', { n: selected.runAttempt ?? 0 })
              }}
            </p>
          </v-alert>
          <v-alert
            v-else-if="selected.queuedReason"
            type="info"
            variant="tonal"
            class="mb-4"
            data-test="queued"
          >
            {{
              t(`adminQuestions.queued.${selected.queuedReason}`, {
                reason: selected.queuedReason,
              })
            }}
          </v-alert>

          <QuestionArticlePreview
            v-if="selected.status !== 'failed'"
            :reformulation="selected.reformulation"
            :article="selected.article"
          />

          <div v-if="selected.status === 'failed'" class="d-flex ga-2 mt-4">
            <v-btn
              color="primary"
              :loading="busy"
              data-test="retry"
              @click="onRetry"
              >{{ t('adminQuestions.retry') }}</v-btn
            >
            <v-btn
              color="error"
              variant="outlined"
              :disabled="busy"
              data-test="reject"
              @click="startAction('reject')"
              >{{ t('adminQuestions.reject') }}</v-btn
            >
          </div>
          <div v-else class="d-flex flex-wrap ga-2 mt-4">
            <v-btn
              color="state-success-bg"
              :loading="busy"
              data-test="approve"
              @click="onApprove"
              >{{ t('adminQuestions.approve') }}</v-btn
            >
            <v-btn
              color="error"
              variant="outlined"
              :disabled="busy"
              data-test="reject"
              @click="startAction('reject')"
              >{{ t('adminQuestions.reject') }}</v-btn
            >
            <v-btn
              variant="outlined"
              :disabled="busy"
              data-test="regenerate"
              @click="startAction('regenerate')"
              >{{ t('adminQuestions.regenerate') }}</v-btn
            >
          </div>
        </v-card>
      </v-col>
    </v-row>

    <v-dialog v-model="dialogOpen" max-width="520">
      <v-card v-if="pendingAction">
        <v-card-title>{{
          t(`adminQuestions.${pendingAction}Title`)
        }}</v-card-title>
        <v-card-text>
          <p class="text-body-medium mb-3">
            {{ t(`adminQuestions.${pendingAction}Hint`) }}
          </p>
          <v-textarea
            v-model="text"
            :label="t(`adminQuestions.${pendingAction}Label`)"
            rows="3"
            data-test="action-text"
          />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn @click="pendingAction = null">{{
            t('adminQuestions.cancel')
          }}</v-btn>
          <v-btn
            color="primary"
            :disabled="!text.trim()"
            :loading="busy"
            data-test="action-submit"
            @click="submitAction"
            >{{ t('adminQuestions.confirm') }}</v-btn
          >
        </v-card-actions>
      </v-card>
    </v-dialog>
  </div>
</template>
