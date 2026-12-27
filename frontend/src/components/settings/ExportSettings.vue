<template>
  <div class="export-settings">
    <div v-show="section === 'all' || section === 'gobd'" data-testid="export-section-gobd">
      <GobdExportSettings />
      <AuditPackageExport />
    </div>
    <div v-show="section === 'all' || section === 'company-export'" data-testid="export-section-company-export">
      <CompanyExportSettings />
    </div>
    <div v-show="section === 'all' || section === 'company-import'" data-testid="export-section-company-import">
      <CompanyImportSettings />
    </div>
  </div>
</template>

<script setup lang="ts">
import GobdExportSettings from './GobdExportSettings.vue'
import AuditPackageExport from './AuditPackageExport.vue'
import CompanyExportSettings from './CompanyExportSettings.vue'
import CompanyImportSettings from './CompanyImportSettings.vue'

/**
 * Settings → Daten & Export: the GoBD export for the tax audit, and the company export and its
 * import (#17, #76). Keeps each section mounted with `v-show` so switching tabs does not drop
 * in-flight exports, imports, progress or errors.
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
