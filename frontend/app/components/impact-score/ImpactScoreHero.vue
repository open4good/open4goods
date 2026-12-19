<template>
  <PageBanner
    :title="t('impactScorePage.hero.title')"
    :heading-id="headingId"
    :breadcrumbs="[
      { title: t('navigation.home'), link: '/' },
      { title: t('impactScorePage.hero.title') },
    ]"
    :breadcrumb-aria-label="t('navigation.breadcrumbAriaLabel')"
  >
    <template #intro>
      <p>{{ t('impactScorePage.hero.intro') }}</p>
    </template>
  </PageBanner>
</template>

<script setup lang="ts">
// Async: a static import would move the banner stylesheet to other CSS chunks (config/style-chunks.ts).
const PageBanner = defineAsyncComponent(
  () => import('~/components/shared/hero/PageBanner.vue')
)

const { t } = useI18n()
// DA v1: common white banner with a rule (docs/design/bandeau-en-tete.md, pages ImpactScore).
const headingId = useId()
</script>
