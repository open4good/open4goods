<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import TeamMemberCard from './TeamMemberCard.vue'
import type { Member } from '~~/shared/api-client'

interface Props {
  title: string
  members?: Member[]
  descriptionBlocId?: string
  id?: string
  memberVariant?: 'core' | 'contributor'
}

const props = withDefaults(defineProps<Props>(), {
  members: () => [],
  id: undefined,
  descriptionBlocId: undefined,
  memberVariant: 'core',
})

const generatedId = useId()
const headingId = computed(() => props.id ?? generatedId)
const regionLabelledBy = computed(() => headingId.value)

const hasMembers = computed(() => props.members.length > 0)
const { t } = useI18n()
</script>

<template>
  <section
    :id="props.id"
    class="team-members-section"
    role="region"
    :aria-labelledby="regionLabelledBy"
  >
    <v-container class="py-12 px-4 mx-auto" max-width="xl">
      <div class="team-members-section__header">
        <h2 :id="headingId" class="team-members-section__title">
          {{ props.title }}
        </h2>
      </div>

      <v-row v-if="hasMembers" class="mt-2" align="stretch">
        <v-col
          v-for="member in props.members"
          :key="member.name"
          cols="12"
          sm="6"
          lg="4"
          xl="3"
          class="d-flex"
        >
          <TeamMemberCard
            :member="member"
            :variant="props.memberVariant"
            class="flex-grow-1"
          />
        </v-col>
      </v-row>

      <v-alert v-else type="info" variant="tonal" border="start" class="mt-6">
        {{ t('team.sections.empty') }}
      </v-alert>
    </v-container>
  </section>
</template>

<style scoped lang="sass">
.team-members-section
  &__header
    margin-bottom: var(--space-32)

  &__title
    font-size: clamp(1.8rem, 3vw, 2.5rem)
    font-weight: 700
    margin: 0
</style>
