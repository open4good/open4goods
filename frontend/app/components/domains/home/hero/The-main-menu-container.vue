<script lang="ts" setup>
const emit = defineEmits<{
  (event: 'toggle-drawer'): void
}>()

const handleToggleDrawer = () => emit('toggle-drawer')
</script>

<template>
  <v-app-bar app flat color="surface-default" class="main-menu-app-bar">
    <v-container fluid class="py-0 mt-2">
      <div class="d-flex align-center w-100">
        <v-app-bar-title
          class="main-menu-app-bar__title d-flex align-center mt-sm"
        >
          <the-main-logo />
        </v-app-bar-title>
        <the-hero-menu
          class="flex-grow-1 ml-4"
          @toggle-drawer="handleToggleDrawer"
        />
      </div>
    </v-container>
  </v-app-bar>
</template>

<style lang="sass" scoped>
.main-menu-app-bar
  color: rgb(var(--v-theme-text-neutral-strong))
  background-color: rgb(var(--v-theme-surface-default))
  border-radius: 0 0 var(--app-bar-radius) var(--app-bar-radius)
  box-shadow: 0 16px 28px rgba(var(--v-theme-shadow-primary-600), 0.12);

  // Sized on the logo (`flex: 1` in Vuetify): it stays whole while the empty space before the menu gives way,
  // and shrinks only for the open search field.
  &__title
    flex: 0 1 auto

// DA v1 (GOU-3893): the header has its own role (`surface.header`, couleurs.md § 1), not the page surface.
.v-theme--nudger-v1 .main-menu-app-bar,
.v-theme--dark-v1 .main-menu-app-bar
  background-color: rgb(var(--v-theme-surface-header)) !important

@media (max-width: 959px)
  .main-menu-app-bar
    padding-inline: 8px
</style>
