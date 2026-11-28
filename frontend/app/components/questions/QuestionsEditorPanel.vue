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
} = useQuestionsEditor()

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
            <div class="text-caption text-medium-emphasis">
              {{ item.verticalId }} · {{ formatDate(item.createdAt) }}
            </div>
          </v-list-item>
        </v-list>
      </v-col>

      <v-col v-if="selected" cols="12" md="7">
        <v-card variant="outlined" class="pa-4" data-test="question-detail">
          <p class="text-subtitle-2">{{ t('adminQuestions.original') }}</p>
          <p class="mb-4">{{ selected.question }}</p>
          <p v-if="selected.regenerationNote" class="text-caption mb-2">
            {{
              t('adminQuestions.lastNote', { note: selected.regenerationNote })
            }}
          </p>

          <QuestionArticlePreview
            :reformulation="selected.reformulation"
            :article="selected.article"
          />

          <div class="d-flex flex-wrap ga-2 mt-4">
            <v-btn
              color="success"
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
          <p class="text-body-2 mb-3">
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
