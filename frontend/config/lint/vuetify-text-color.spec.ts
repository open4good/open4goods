// @vitest-environment node
import { resolve } from 'node:path'
import { ESLint } from 'eslint'
import { describe, expect, it } from 'vitest'

// Vuetify strips a leading `text-` from a text colour: `color="text-neutral-secondary"` renders the missing
// class `text-neutral-secondary`. The project ESLint config refuses it (GOU-4144).
const RULE = 'vue/no-restricted-static-attribute'

const lintTemplate = async (template: string) => {
  const eslint = new ESLint({ cwd: process.cwd() })
  const [result] = await eslint.lintText(
    `<template>\n${template}\n</template>\n`,
    {
      filePath: resolve(process.cwd(), 'app/components/LintProbe.vue'),
    }
  )
  return result!.messages.filter(message => message.ruleId === RULE)
}

describe('ESLint guard on Vuetify text colours', () => {
  it('refuses a colour prop with a single text- prefix', async () => {
    const messages = await lintTemplate(
      '  <v-btn color="text-neutral-secondary" />\n  <v-divider color="text-on-inverse" />'
    )

    expect(messages.map(message => [message.line, message.severity])).toEqual([
      [2, 2],
      [3, 2],
    ])
  })

  it('accepts the doubled prefix and other colours', async () => {
    const messages = await lintTemplate(
      '  <v-btn color="text-text-neutral-secondary" />\n  <v-icon color="primary" />\n  <transition name="fade" />'
    )

    expect(messages).toEqual([])
  })
})
