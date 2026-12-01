<template>
  <span
    v-if="tone"
    class="energy-class-arrow"
    :class="`energy-class-arrow--${tone}`"
    role="img"
    :aria-label="t('product.hero.energyClassAria', { label })"
  >
    {{ label }}
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  normalizeEnergyClass,
  resolveEnergyClassTone,
} from '~/utils/_product-energy-class'

/** EU energy label arrow (A-G scale colours) for the product hero. */
const props = defineProps<{
  energyClass: string | null | undefined
}>()

const { t } = useI18n()

const label = computed(() => normalizeEnergyClass(props.energyClass) ?? '')
const tone = computed(() => resolveEnergyClassTone(label.value))
</script>

<style scoped>
.energy-class-arrow {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  min-width: 3.25rem;
  height: 2.25rem;
  padding: 0 1.1rem 0 0.7rem;
  box-sizing: border-box;
  clip-path: polygon(0 0, 76% 0, 100% 50%, 76% 100%, 0 100%);
  font-size: 1.3rem;
  font-weight: 800;
  line-height: 1;
  /* Dark text on every arrow: it passes 3:1 (large bold text) on all seven
     colours, white fails on the light C to E ones. */
  color: #101828;
}

.energy-class-arrow--a {
  background: rgb(var(--v-theme-energy-class-a));
}

.energy-class-arrow--b {
  background: rgb(var(--v-theme-energy-class-b));
}

.energy-class-arrow--c {
  background: rgb(var(--v-theme-energy-class-c));
}

.energy-class-arrow--d {
  background: rgb(var(--v-theme-energy-class-d));
}

.energy-class-arrow--e {
  background: rgb(var(--v-theme-energy-class-e));
}

.energy-class-arrow--f {
  background: rgb(var(--v-theme-energy-class-f));
}

.energy-class-arrow--g {
  background: rgb(var(--v-theme-energy-class-g));
}
</style>
