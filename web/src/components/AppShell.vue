<template>
  <div class="travel-shell">
    <TheHeader />
    <div class="travel-shell__content"><slot /></div>
  </div>
</template>

<script setup>
import TheHeader from './the-header.vue'
</script>

<style scoped>
.travel-shell {
  min-height: 100dvh;
  background: var(--travel-color-bg);
}

.travel-shell__content {
  padding-top: var(--travel-header-height);
}
</style>
