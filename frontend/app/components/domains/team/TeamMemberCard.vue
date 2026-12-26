<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import type { Member } from '~~/shared/api-client'
import { _slugify } from '~~/shared/utils/_slugify'

interface Props {
  member: Member
  variant?: 'core' | 'contributor'
}

const props = withDefaults(defineProps<Props>(), {
  variant: 'core',
})

const { t } = useI18n()

const titleId = useId()
const descriptionId = useId()

const displayName = computed(
  () => props.member.name?.trim() || t('team.cards.unknownName')
)

const baseBlocId = computed(() => {
  const explicit = props.member.blocId?.trim()
  if (explicit) {
    return explicit
  }

  const slug = _slugify(props.member.name ?? '')
  if (!slug) {
    return ''
  }

  return `pages:team:${slug}:`
})

const titleBlocId = computed(() => {
  const base = baseBlocId.value
  if (!base) {
    return ''
  }

  return base.endsWith(':') ? `${base.slice(0, -1)}-title:` : `${base}-title`
})

const portraitAlt = computed(() =>
  t('team.cards.portraitAlt', { name: displayName.value })
)

const linkedInLabel = computed(() =>
  t('team.cards.linkedIn', { name: displayName.value })
)

const hasLinkedIn = computed(() => Boolean(props.member.linkedInUrl))
</script>

<template>
  <v-card
    class="team-member-card"
    variant="flat"
    role="article"
    :aria-labelledby="titleId"
    :aria-describedby="descriptionId"
  >
    <div class="team-member-card__avatar" aria-hidden="true">
      <NuxtImg
        :src="props.member.imageUrl || '/nudger-icon-512x512.png'"
        :alt="portraitAlt"
        width="128"
        height="128"
        class="team-member-card__image"
        loading="lazy"
      />
    </div>

    <v-card-item>
      <v-card-title :id="titleId" class="team-member-card__name">
        {{ displayName }}
      </v-card-title>
      <div class="team-member-card__title">
        <TextContent :bloc-id="titleBlocId" :ipsum-length="8" />
      </div>
    </v-card-item>

    <v-card-text :id="descriptionId" class="team-member-card__bio">
      <TextContent :bloc-id="baseBlocId" :ipsum-length="60" />
    </v-card-text>

    <v-card-actions v-if="hasLinkedIn" class="team-member-card__actions">
      <v-btn
        :href="props.member.linkedInUrl"
        target="_blank"
        rel="noopener noreferrer"
        color="text-text-link"
        variant="tonal"
        prepend-icon="mdi-linkedin"
        :aria-label="linkedInLabel"
      >
        {{ t('team.cards.connect') }}
      </v-btn>
    </v-card-actions>
  </v-card>
</template>

<style scoped lang="sass">
.team-member-card
  display: flex
  flex-direction: column
  height: 100%
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: var(--radius-card)
  background: rgb(var(--v-theme-surface-card))

  &__avatar
    width: 72px
    height: 72px
    margin: var(--space-16) var(--space-16) 0

  &__image
    display: block
    border-radius: 50%
    width: 100%
    height: 100%
    object-fit: cover

  &__name
    font-weight: 700
    font-size: var(--font-size-title-3)
    white-space: normal

  // Not a `v-card-subtitle`: its own opacity took the role under 4.5:1 (GOU-5340).
  &__title
    color: rgb(var(--v-theme-text-neutral-secondary))
    font-size: var(--font-size-small)

  &__title :deep(.text-content),
  &__bio :deep(.text-content)
    padding: 0

  &__bio
    font-size: var(--font-size-body)

  // The buttons of a row of cards are on one line, under biographies of any length.
  &__actions
    margin-top: auto
    padding: 0 var(--space-16) var(--space-16)
</style>
