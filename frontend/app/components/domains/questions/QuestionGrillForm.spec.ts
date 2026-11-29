import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import QuestionGrillForm from './QuestionGrillForm.vue'

const questions = [
  {
    id: 'q1',
    text: 'Budget ?',
    options: ['Moins de 400 €', 'Plus de 400 €', 'Autre'],
    multiple: false,
  },
  { id: 'q2', text: 'Usage ?', options: ['Famille', 'Solo'], multiple: true },
]

describe('QuestionGrillForm', () => {
  it('keeps the submit button disabled until every question is answered', async () => {
    const wrapper = await mountSuspended(QuestionGrillForm, {
      props: { questions, submitting: false },
    })
    expect(
      wrapper.find('[data-test="grill-submit"]').attributes('disabled')
    ).toBeDefined()
    expect(wrapper.text()).toContain('Autre')
  })

  it('emits one answer per question with the chosen options', async () => {
    const wrapper = await mountSuspended(QuestionGrillForm, {
      props: { questions, submitting: false },
    })
    const radios = wrapper.findAll('input[type="radio"]')
    await radios[2]!.setValue(true) // « Autre »
    const boxes = wrapper.findAll('input[type="checkbox"]')
    await boxes[0]!.setValue(true)
    await boxes[1]!.setValue(true)
    await wrapper.find('form').trigger('submit')

    expect(wrapper.emitted('submit')?.[0]?.[0]).toEqual([
      { questionId: 'q1', choices: ['Autre'] },
      { questionId: 'q2', choices: ['Famille', 'Solo'] },
    ])
  })
})
