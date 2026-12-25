<template>
  <v-card
    class="question-form"
    rounded="xl"
    elevation="4"
    aria-labelledby="question-form-title"
  >
    <v-card-text class="pa-4 pa-sm-6">
      <h2 id="question-form-title" class="text-title-large mb-2">
        {{ t('questions.form.title') }}
      </h2>

      <v-alert
        type="info"
        variant="tonal"
        density="comfortable"
        class="mb-4"
        icon="mdi-shield-account-outline"
        data-test="question-publication-notice"
      >
        <strong>{{ t('questions.form.notice.title') }}</strong>
        {{ t('questions.form.notice.body') }}
      </v-alert>

      <v-alert
        v-if="!enabled"
        type="warning"
        variant="tonal"
        class="mb-4"
        data-test="question-disabled"
      >
        {{ t('questions.form.disabled') }}
      </v-alert>

      <v-form
        ref="formRef"
        :disabled="submitting"
        @submit.prevent="handleSubmit"
      >
        <v-select
          v-if="showVerticalPicker"
          v-model="verticalId"
          :items="verticalItems"
          item-title="title"
          item-value="value"
          :label="t('questions.form.vertical.label')"
          :hint="t('questions.form.vertical.hint')"
          :rules="verticalRules"
          persistent-hint
          variant="outlined"
          class="mb-3"
        />

        <v-textarea
          v-model="question"
          :label="t('questions.form.question.label')"
          :placeholder="t('questions.form.question.placeholder')"
          :rules="questionRules"
          :counter="MAX_QUESTION_LENGTH"
          :maxlength="MAX_QUESTION_LENGTH"
          rows="3"
          auto-grow
          variant="outlined"
          prepend-inner-icon="mdi-help-circle-outline"
        />

        <v-expand-transition>
          <div v-if="suggestions.length" data-test="question-suggestions">
            <p class="text-label-large mb-1">
              {{ t('questions.form.suggestions.title') }}
            </p>
            <v-list
              density="compact"
              lines="two"
              class="question-form__suggestions rounded-lg mb-3"
            >
              <v-list-item
                v-for="suggestion in suggestions"
                :key="`${suggestion.verticalId}-${suggestion.slug}`"
                :to="suggestionPath(suggestion)"
                :title="suggestion.title || suggestion.reformulation"
                :subtitle="
                  suggestion.title ? suggestion.reformulation : undefined
                "
                prepend-icon="mdi-text-box-check-outline"
              />
            </v-list>
          </div>
        </v-expand-transition>

        <v-text-field
          v-model="email"
          type="email"
          autocomplete="email"
          :label="t('questions.form.email.label')"
          :hint="t('questions.form.email.hint')"
          :rules="emailRules"
          persistent-hint
          variant="outlined"
          prepend-inner-icon="mdi-email-outline"
          class="mb-4"
        />

        <div class="question-form__captcha mb-4">
          <ClientOnly v-if="siteKey">
            <VueHcaptcha
              :key="captchaTheme"
              ref="captchaRef"
              :sitekey="siteKey"
              :language="captchaLocale"
              :theme="captchaTheme"
              @verify="handleCaptchaVerify"
              @expired="handleCaptchaReset"
              @error="handleCaptchaReset"
            />
          </ClientOnly>
          <v-alert v-else type="warning" variant="tonal" density="compact">
            {{ t('questions.form.errors.missingSiteKey') }}
          </v-alert>
        </div>

        <v-alert
          v-if="errorMessage"
          type="error"
          variant="tonal"
          class="mb-4"
          role="alert"
          data-test="question-error"
        >
          {{ errorMessage }}
        </v-alert>

        <v-btn
          type="submit"
          color="primary"
          size="large"
          block
          :loading="submitting"
          :disabled="!enabled || !siteKey || !captchaToken"
          prepend-icon="mdi-send-outline"
          data-test="question-submit"
        >
          {{ t('questions.form.submit') }}
        </v-btn>
      </v-form>
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import type { DeepReadonly } from 'vue'
import type { VForm } from 'vuetify/components'
import type {
  QuestionSummaryDto,
  VerticalConfigDto,
} from '~~/shared/api-client'
import {
  buildQuestionHubPath,
  buildQuestionPagePath,
} from '~~/shared/utils/question-article'
import { buildQuestionTrackingPath } from '~~/shared/utils/question-tracking-url'
import type { QuestionEntryPoint } from '~/composables/questions/useQuestionsAnalytics'
import { useQuestionsAnalytics } from '~/composables/questions/useQuestionsAnalytics'

const MIN_QUESTION_LENGTH = 10
const MAX_QUESTION_LENGTH = 500
const SIMILAR_DEBOUNCE_MS = 400

const props = withDefaults(
  defineProps<{
    verticals?: readonly DeepReadonly<VerticalConfigDto>[]
    initialVerticalId?: string
    initialQuestion?: string
    source?: QuestionEntryPoint
  }>(),
  {
    verticals: () => [],
    initialVerticalId: '',
    initialQuestion: '',
    source: 'hub',
  }
)

const { t, locale } = useI18n()
const theme = useTheme()
const runtimeConfig = useRuntimeConfig()
const { $fetch: csrfFetch } = useNuxtApp()
const { trackSubmit } = useQuestionsAnalytics()
const VueHcaptcha = defineAsyncComponent(
  () => import('@hcaptcha/vue3-hcaptcha')
)

const formRef = ref<InstanceType<typeof VForm> | null>(null)
const captchaRef = ref<InstanceType<typeof VueHcaptcha> | null>(null)
const verticalId = ref(props.initialVerticalId)
const question = ref(props.initialQuestion)
const email = ref('')
const captchaToken = ref('')
const submitting = ref(false)
const errorMessage = ref<string | null>(null)
const suggestions = ref<QuestionSummaryDto[]>([])

const enabled = computed(() => Boolean(runtimeConfig.public.questionsEnabled))
const siteKey = computed(() =>
  String(runtimeConfig.public.hcaptchaSiteKey ?? '')
)
const captchaTheme = computed(() =>
  theme.global.current.value.dark ? 'dark' : 'light'
)
// hCaptcha reads its theme once: the widget is rebuilt with the theme, and the former widget takes its token away.
watch(captchaTheme, () => {
  captchaToken.value = ''
})
const captchaLocale = computed(() => new Intl.Locale(locale.value).language)

// The vertical is fixed from a category or product page, chosen on the hub.
const showVerticalPicker = computed(() => !props.initialVerticalId)
const verticalItems = computed(() =>
  props.verticals
    .filter(vertical => vertical.id && vertical.verticalHomeTitle)
    .map(vertical => ({
      title: vertical.verticalHomeTitle as string,
      value: vertical.id as string,
    }))
)
const verticalRules = computed(() => [
  (value: string) => !!value || t('questions.form.errors.vertical'),
])
const questionRules = computed(() => [
  (value: string) =>
    (value?.trim().length ?? 0) >= MIN_QUESTION_LENGTH ||
    t('questions.form.errors.questionLength', { min: MIN_QUESTION_LENGTH }),
])
const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/u
const emailRules = computed(() => [
  (value: string) =>
    !value?.trim() ||
    emailPattern.test(value.trim()) ||
    t('questions.form.errors.email'),
])

// Published pages are keyed by vertical id, like the `[categorySlug]/questions/[slug]` route.
const suggestionPath = ({ verticalId, slug }: QuestionSummaryDto) =>
  verticalId && slug
    ? buildQuestionPagePath(locale.value, verticalId, slug)
    : buildQuestionHubPath(locale.value)

// The text goes in a POST body, never in a URL (GOU-2996); only the latest
// debounced request stays active.
let similarTimer: ReturnType<typeof setTimeout> | undefined
let similarController: AbortController | undefined
const cancelSimilar = () => {
  clearTimeout(similarTimer)
  similarController?.abort()
  similarController = undefined
}
watch(question, value => {
  cancelSimilar()
  const text = value?.trim() ?? ''
  if (!enabled.value || text.length < MIN_QUESTION_LENGTH) {
    suggestions.value = []
    return
  }
  similarTimer = setTimeout(async () => {
    const controller = new AbortController()
    similarController = controller
    try {
      suggestions.value = await csrfFetch<QuestionSummaryDto[]>(
        '/api/questions/similar',
        {
          method: 'POST',
          body: { q: text },
          signal: controller.signal,
        }
      )
    } catch {
      if (!controller.signal.aborted) {
        suggestions.value = []
      }
    } finally {
      if (similarController === controller) {
        similarController = undefined
      }
    }
  }, SIMILAR_DEBOUNCE_MS)
})
onBeforeUnmount(cancelSimilar)

const handleCaptchaVerify = (token: string) => {
  captchaToken.value = token
}
const handleCaptchaReset = () => {
  captchaToken.value = ''
  captchaRef.value?.reset()
}

const messageFor = (error: unknown): string => {
  const status =
    (error as { statusCode?: number; status?: number })?.statusCode ??
    (error as { status?: number })?.status
  if (status === 429) return t('questions.form.errors.rateLimited')
  if (status === 404) return t('questions.form.disabled')
  if (status === 400) return t('questions.form.errors.rejected')
  return t('questions.form.errors.generic')
}

const handleSubmit = async () => {
  errorMessage.value = null
  const validation = await formRef.value?.validate()
  if (!validation?.valid || !captchaToken.value) {
    return
  }

  submitting.value = true
  try {
    const response = await csrfFetch<{ trackingToken?: string }>(
      '/api/questions',
      {
        method: 'POST',
        body: {
          verticalId: verticalId.value,
          question: question.value.trim(),
          email: email.value.trim() || undefined,
          hCaptchaResponse: captchaToken.value,
        },
      }
    )
    if (!response.trackingToken) {
      throw new Error('Missing tracking token')
    }
    trackSubmit(props.source, verticalId.value)
    await navigateTo(
      buildQuestionTrackingPath(response.trackingToken, locale.value)
    )
  } catch (error) {
    errorMessage.value = messageFor(error)
    handleCaptchaReset()
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped lang="sass">
.question-form
  max-width: 720px
  margin-inline: auto

  &__captcha
    display: flex
    justify-content: center
    min-height: 78px
    overflow-x: auto

  &__suggestions
    background: rgb(var(--v-theme-surface-primary-050))
</style>
