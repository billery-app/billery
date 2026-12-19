<template>
  <div class="export-settings">
    <GobdExportSettings v-if="section === 'all' || section === 'gobd'" />
    <CompanyExportSettings v-if="section === 'all' || section === 'company-export'" id="company-export" tabindex="-1" />
    <CompanyImportSettings v-if="section === 'all' || section === 'company-import'" id="company-import" tabindex="-1" />
  </div>
</template>

<script setup lang="ts">
import GobdExportSettings from './GobdExportSettings.vue'
import CompanyExportSettings from './CompanyExportSettings.vue'
import CompanyImportSettings from './CompanyImportSettings.vue'

/**
 * Settings → Daten & Export: the GoBD export for the tax audit, and the company export and its
 * import (#17, #76). Renders one tab section or all sections when mounted standalone.
 */
withDefaults(defineProps<{
  section?: 'all' | 'gobd' | 'company-export' | 'company-import'
}>(), {
  section: 'all'
})
</script>

<style scoped>
.export-settings { display: flex; flex-direction: column; gap: var(--space-4); }
</style>
