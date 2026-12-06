<template>
  <div class="export-settings">
    <GobdExportSettings />
    <CompanyExportSettings />
  </div>
</template>

<script setup lang="ts">
import GobdExportSettings from './GobdExportSettings.vue'
import CompanyExportSettings from './CompanyExportSettings.vue'

/** Settings → Daten & Export: the GoBD export for the tax audit and the company export (#17, #76). */
</script>

<style scoped>
.export-settings { display: flex; flex-direction: column; gap: var(--space-4); }
</style>
