<template>
  <v-card
    class="question-grill pa-4 pa-sm-6"
    rounded="xl"
    elevation="4"
    data-test="question-grill"
  >
    <h2 ref="titleRef" tabindex="-1" class="text-title-large mb-1">
      {{ t('questions.tracking.grill.title') }}
    </h2>
    <p class="text-body-medium text-medium-emphasis mb-4">
      {{ t('questions.tracking.grill.subtitle') }}
    </p>

    <v-form @submit.prevent="submit">
      <fieldset
        v-for="item in questions"
        :key="item.id"
        class="question-grill__item mb-5"
      >
        <legend class="text-title-large font-weight-semibold mb-2">
          {{ item.text }}
        </legend>
        <v-radio-group
          v-if="!item.multiple"
          :model-value="selection[item.id ?? '']?.[0]"
          hide-details
          @update:model-value="select(item, $event as string)"
        >
          <v-radio
            v-for="option in item.options"
            :key="option"
            :label="option"
            :value="option"
          />
        </v-radio-group>
        <template v-else>
          <v-checkbox
            v-for="option in item.options"
            :key="option"
            :model-value="selection[item.id ?? '']?.includes(option) ?? false"
            :label="option"
            density="comfortable"
            hide-details
            @update:model-value="toggle(item, option, Boolean($event))"
          />
        </template>
      </fieldset>

      <v-btn
        type="submit"
        color="primary"
        size="large"
        block
        :loading="submitting"
        :disabled="!complete"
        data-test="grill-submit"
      >
        {{ t('questions.tracking.grill.submit') }}
      </v-btn>
    </v-form>
  </v-card>
</template>

<script setup lang="ts">
import type { GrillAnswerDto, GrillQuestionDto } from '~~/shared/api-client'

const props = defineProps<{
  questions: GrillQuestionDto[]
  submitting: boolean
}>()

const emit = defineEmits<{
  (event: 'submit', answers: GrillAnswerDto[]): void
}>()

const { t } = useI18n()
const titleRef = ref<HTMLElement | null>(null)
defineExpose({ focusTitle: () => titleRef.value?.focus() })
const selection = reactive<Record<string, string[]>>({})

const select = (item: GrillQuestionDto, option: string) => {
  selection[item.id ?? ''] = [option]
}

const toggle = (item: GrillQuestionDto, option: string, checked: boolean) => {
  const key = item.id ?? ''
  const current = selection[key] ?? []
  selection[key] = checked
    ? [...current.filter(value => value !== option), option]
    : current.filter(value => value !== option)
}

const complete = computed(() =>
  props.questions.every(item => (selection[item.id ?? '']?.length ?? 0) > 0)
)

const submit = () => {
  if (!complete.value) {
    return
  }
  emit(
    'submit',
    props.questions.map(item => ({
      questionId: item.id ?? '',
      choices: selection[item.id ?? ''] ?? [],
    }))
  )
}
</script>

<style scoped lang="sass">
.question-grill
  max-width: 720px
  margin-inline: auto

  &__item
    border: 0
    padding: 0
    margin-inline: 0
</style>
