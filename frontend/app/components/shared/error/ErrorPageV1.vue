<template>
  <div>
    <!-- DA v1 (docs/design/bandeau-en-tete.md, choice 9 A): white banner with a rule, the search as its action. -->
    <PageBanner
      :title="pageStrings.title"
      heading-id="error-page-title"
      :meta="pageStrings.statusMessage"
    >
      <template #intro>
        <p>{{ pageStrings.description }}</p>
      </template>
      <template v-if="is404" #action>
        <form
          class="error-page__search"
          role="search"
          method="get"
          :action="searchPath"
          data-testid="error-page-search"
          @submit.prevent="emit('search')"
        >
          <v-text-field
            v-model="searchQuery"
            name="q"
            type="search"
            :label="searchStrings.label"
            :placeholder="searchStrings.placeholder"
            prepend-inner-icon="mdi-magnify"
            variant="outlined"
            density="comfortable"
            hide-details
            autocomplete="off"
            @keydown.enter.prevent="emit('search')"
          >
            <!-- VField cancels a click whose target is not the focused element (GOU-4140): .stop keeps it away. -->
            <template #append-inner>
              <v-btn
                type="submit"
                icon="mdi-arrow-right"
                variant="plain"
                size="small"
                :aria-label="searchStrings.submit"
                @click.stop
              />
            </template>
          </v-text-field>
        </form>
      </template>
    </PageBanner>

    <div class="error-page-v1">
      <p class="error-page__helper">{{ pageStrings.helper }}</p>

      <nav
        v-if="is404 && categoryLinks.length"
        class="error-page__categories"
        aria-labelledby="error-page-categories-title"
        data-testid="error-page-categories"
      >
        <h2
          id="error-page-categories-title"
          class="error-page__categories-title"
        >
          {{ categoriesTitle }}
        </h2>
        <ul class="error-page__categories-list">
          <li v-for="link in categoryLinks" :key="link.id">
            <NuxtLink :to="link.href" class="error-page__category-link">
              {{ link.title }}
            </NuxtLink>
          </li>
        </ul>
      </nav>

      <div
        class="error-page__actions"
        role="group"
        :aria-label="actionsAriaLabel"
      >
        <v-btn
          color="primary"
          class="error-page__action"
          size="large"
          prepend-icon="mdi-home"
          @click="emit('go-home')"
        >
          {{ actionLabels.goHome }}
        </v-btn>
        <v-btn
          variant="text"
          color="action-secondary"
          class="error-page__action"
          size="large"
          prepend-icon="mdi-lifebuoy"
          @click="emit('contact-support')"
        >
          {{ actionLabels.contactSupport }}
        </v-btn>
      </div>

      <section
        v-if="!is404 && (errorMessage || errorStack)"
        class="error-page__debug"
        aria-labelledby="error-debug-heading"
      >
        <h2 id="error-debug-heading" class="error-page__debug-title">
          {{ debugStrings.title }}
        </h2>
        <p v-if="errorMessage" class="error-page__debug-message">
          <span class="error-page__debug-label">{{
            debugStrings.messageLabel
          }}</span>
          <span class="error-page__debug-value">{{ errorMessage }}</span>
        </p>
        <div v-if="errorStack" class="error-page__debug-stack">
          <p class="error-page__debug-label">
            {{ debugStrings.stackLabel }}
          </p>
          <pre class="error-page__debug-stack-content">{{ errorStack }}</pre>
        </div>
        <p v-else-if="errorMessage" class="error-page__debug-empty">
          {{ debugStrings.empty }}
        </p>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
// Rendered by app/error.vue when designV1Enabled is on, loaded async so that the error page
// adds nothing to the entry chunk while the flag is off (GOU-4007). The strings and handlers
// stay in error.vue.
import PageBanner from '~/components/shared/hero/PageBanner.vue'

defineProps<{
  pageStrings: {
    title: string
    description: string
    helper: string
    statusMessage: string
  }
  is404: boolean
  searchPath: string
  searchStrings: { label: string; placeholder: string; submit: string }
  categoriesTitle: string
  categoryLinks: { id: string; title: string; href: string }[]
  actionsAriaLabel: string
  actionLabels: { goHome: string; contactSupport: string }
  debugStrings: {
    title: string
    messageLabel: string
    stackLabel: string
    empty: string
  }
  errorMessage: string
  errorStack: string
}>()

const searchQuery = defineModel<string>('searchQuery', { required: true })

const emit = defineEmits<{
  search: []
  'go-home': []
  'contact-support': []
}>()
</script>

<style scoped lang="sass">
// The content under the banner sits in its page column (PageBanner.vue): content-box puts its
// content edge on the one of the banner title, its padding outside the column.
.error-page-v1
  box-sizing: content-box
  max-width: calc(var(--layout-content-max-width) - 2 * var(--space-16))
  margin-inline: auto
  padding: var(--space-24) var(--space-16) var(--space-48)

  @media (min-width: 960px)
    padding-inline: var(--space-24)

.error-page__search
  margin-bottom: 2rem

// Vuetify dims the placeholder (0.38 light, 0.5 dark: 1.85:1 and 3.29:1 in the v1 themes, GOU-4147); the
// secondary text role at full opacity passes AA (7.4:1 light, 8.94:1 dark). Only once the label floats: before,
// Vuetify hides the placeholder under the label.
.error-page__search :deep(.v-field--active input::placeholder)
  color: rgb(var(--v-theme-text-neutral-secondary))
  opacity: 1

.error-page__helper
  font-size: 1rem
  margin-bottom: var(--space-24)
  color: rgb(var(--v-theme-text-secondary))

.error-page__categories
  margin-bottom: var(--space-32)

.error-page__categories-title
  font-size: 1rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))
  margin-bottom: 0.75rem

.error-page__categories-list
  display: flex
  flex-wrap: wrap
  gap: 0.5rem
  list-style: none
  padding: 0
  margin: 0

.error-page__category-link
  display: inline-block
  padding: 0.375rem 0.875rem
  border-radius: 999px
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.8)
  background: rgb(var(--v-theme-surface-primary-050))
  color: rgb(var(--v-theme-text-accent))
  font-weight: 600
  text-decoration: none

  &:hover, &:focus-visible
    background: rgb(var(--v-theme-surface-primary-100))

.error-page__actions
  display: flex
  flex-wrap: wrap
  gap: 0.75rem
  max-width: 720px

.error-page__action
  flex: 1 1 220px
  justify-content: flex-start

.error-page__debug
  display: flex
  flex-direction: column
  gap: 0.75rem
  max-width: 720px
  margin-top: var(--space-32)
  padding-top: 1.5rem
  border-top: 1px solid rgba(var(--v-theme-border-primary-strong), 0.35)

.error-page__debug-title
  font-size: 1rem
  font-weight: 600
  color: rgb(var(--v-theme-text-neutral-strong))

.error-page__debug-label
  display: block
  font-size: 0.875rem
  font-weight: 600
  color: rgba(var(--v-theme-text-neutral-secondary), 0.95)
  margin-bottom: 0.35rem

.error-page__debug-message
  margin: 0

.error-page__debug-value
  display: block
  font-size: 0.95rem
  line-height: 1.5
  color: rgba(var(--v-theme-text-neutral-secondary), 0.95)

.error-page__debug-stack-content
  font-family: var(--font-mono, 'Roboto Mono', ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier', monospace)
  font-size: 0.8rem
  line-height: 1.45
  max-height: 220px
  overflow: auto
  padding: 0.75rem
  border-radius: 12px
  background: rgba(var(--v-theme-surface-primary-080), 0.9)
  color: rgba(var(--v-theme-text-neutral-soft), 1)

.error-page__debug-empty
  font-size: 0.9rem
  color: rgba(var(--v-theme-text-neutral-soft), 0.95)

@media (max-width: 959px)
  .error-page__actions
    flex-direction: column

  .error-page__action
    // In a column the 220 px basis became the height of each button.
    flex: 0 0 auto
    justify-content: center
</style>
