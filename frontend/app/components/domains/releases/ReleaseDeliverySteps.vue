<template>
  <v-card
    tag="aside"
    class="release-delivery"
    rounded="lg"
    aria-labelledby="release-delivery-title"
  >
    <h2 id="release-delivery-title" class="release-delivery__title">
      {{ t('releases.delivery.title') }}
    </h2>
    <ol class="release-delivery__steps">
      <li
        v-for="(step, index) in STEPS"
        :key="step"
        class="release-delivery__step"
      >
        <span class="release-delivery__dot" aria-hidden="true">{{
          index + 1
        }}</span>
        <strong>{{ t(`releases.delivery.steps.${step}.title`) }}</strong>
        {{ ' ' }}
        <small>{{ t(`releases.delivery.steps.${step}.text`) }}</small>
      </li>
    </ol>
    <div class="release-delivery__links">
      <v-btn
        v-for="link in LINKS"
        :key="link.key"
        :href="link.href"
        variant="outlined"
        color="link-on-surface"
        rounded="pill"
        class="release-delivery__link"
      >
        {{ t(`releases.delivery.links.${link.key}`) }}
      </v-btn>
    </div>
  </v-card>
</template>

<script setup lang="ts">
const STEPS = ['merged', 'beta', 'train', 'version'] as const
const LINKS = [
  { key: 'code', href: 'https://github.com/open4good/open4goods' },
  { key: 'releases', href: 'https://github.com/open4good/open4goods/releases' },
] as const

const { t } = useI18n()
</script>

<style scoped lang="sass">
.release-delivery
  padding: 22px 24px

  @media (max-width: 600px)
    padding-inline: 16px

.release-delivery__title
  margin: 0 0 14px
  font-size: 1.25rem

.release-delivery__steps
  position: relative
  margin: 0
  padding: 0
  list-style: none

  &::before
    content: ''
    position: absolute
    inset-inline-start: 15px
    top: 16px
    bottom: 16px
    width: 2px
    background: linear-gradient(rgb(var(--v-theme-brand-gradient-start)), rgb(var(--v-theme-brand-gradient-end)))

.release-delivery__step
  position: relative
  display: grid
  grid-template-columns: 32px 1fr
  column-gap: 12px
  padding: 6px 0 10px

  small
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

.release-delivery__dot
  grid-row: span 2
  display: grid
  place-items: center
  width: 32px
  height: 32px
  border-radius: 50%
  background: rgb(var(--v-theme-brand-gradient-start))
  color: rgb(var(--v-theme-brand-ink))
  font-weight: 800

.release-delivery__links
  display: flex
  flex-wrap: wrap
  gap: 8px
  margin-top: 14px

.release-delivery__link
  border-color: rgb(var(--v-theme-link-underline))
  font-weight: 700
  text-transform: none
  letter-spacing: 0
</style>
