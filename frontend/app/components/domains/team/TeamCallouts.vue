<script setup lang="ts">
import TextContent from '~/components/domains/content/TextContent.vue'

interface Props {
  partnersBlocId: string
  partnersTitle: string
  partnersCta: string
  partnersLink: string
  contactTitle: string
  contactDescription: string
  contactCta: string
  contactLink: string
}

const props = defineProps<Props>()
</script>

<template>
  <section
    class="team-callouts"
    role="region"
    aria-labelledby="team-callouts-title"
  >
    <v-container class="py-12 px-4 mx-auto" max-width="xl">
      <v-row align="stretch">
        <v-col cols="12" lg="8">
          <v-card class="team-callouts__card" variant="flat">
            <v-card-item>
              <h3 id="team-callouts-title" class="team-callouts__title">
                {{ props.partnersTitle }}
              </h3>
            </v-card-item>
            <v-card-text class="team-callouts__text">
              <TextContent
                :bloc-id="props.partnersBlocId"
                :ipsum-length="120"
              />
            </v-card-text>
            <v-card-actions class="px-4">
              <v-btn
                :href="props.partnersLink"
                color="primary"
                variant="flat"
                size="large"
              >
                {{ props.partnersCta }}
              </v-btn>
            </v-card-actions>
          </v-card>
        </v-col>

        <v-col cols="12" lg="4">
          <v-card class="team-callouts__card" variant="flat">
            <v-card-item>
              <h3 class="team-callouts__title">
                {{ props.contactTitle }}
              </h3>
            </v-card-item>
            <v-card-text class="team-callouts__description">
              {{ props.contactDescription }}
            </v-card-text>
            <v-card-actions class="px-4">
              <v-btn
                :href="props.contactLink"
                color="text-text-link"
                variant="tonal"
                size="large"
              >
                {{ props.contactCta }}
              </v-btn>
            </v-card-actions>
          </v-card>
        </v-col>
      </v-row>
    </v-container>
  </section>
</template>

<style scoped lang="sass">
.team-callouts
  &__card
    height: 100%
    display: flex
    flex-direction: column
    justify-content: space-between
    padding: clamp(1.5rem, 3vw, 2.5rem)
    gap: 1.5rem
    border: 1px solid rgb(var(--v-theme-border-subtle))
    border-radius: var(--radius-card)
    background: rgb(var(--v-theme-surface-card))

  &__title
    font-size: clamp(1.6rem, 2.3vw, 2rem)
    font-weight: 700
    margin: 0

  &__text :deep(.text-content)
    padding: 0

  &__text :deep(.cms-sandbox)
    font-size: 1.05rem
    line-height: 1.7

  &__description
    font-size: 1.05rem
    line-height: 1.7
</style>
