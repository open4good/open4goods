<script setup lang="ts">
/**
 * /admin/questions: editor validation of visitor question pages (ADR 0023).
 * Reserved to editors; anyone else gets a 403 error page, also when
 * rendered server-side.
 */
import { hasAdminAccess } from '~~/shared/utils/_roles'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t } = useI18n()
const { isLoggedIn, roles } = useAuth()

const { editRoles } = useRuntimeConfig().public

if (!(
  isLoggedIn.value && hasAdminAccess(roles.value, { allowedRoles: editRoles })
)) {
  throw createError({
    statusCode: 403,
    statusMessage: 'Forbidden',
    fatal: true,
  })
}

useHead({
  title: t('adminQuestions.seo.title'),
  meta: [
    { name: 'robots', content: 'noindex, nofollow' },
    { name: 'description', content: t('adminQuestions.seo.description') },
    { property: 'og:title', content: t('adminQuestions.seo.title') },
    {
      property: 'og:description',
      content: t('adminQuestions.seo.description'),
    },
  ],
})
</script>

<template>
  <v-container fluid class="pa-4 pa-md-6">
    <h1 class="text-headline-small font-weight-bold mb-4">
      {{ t('adminQuestions.title') }}
    </h1>
    <QuestionsEditorPanel />
  </v-container>
</template>
