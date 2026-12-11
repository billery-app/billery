<template>
  <section class="card datev-export" data-testid="datev-export">
    <h2>{{ $t('datev.export.title') }}</h2>
    <p class="muted">{{ $t('datev.export.description') }}</p>
    <p class="notice-preview" role="note">{{ $t('datev.export.preview') }}</p>
    <div class="export-row">
      <label>{{ $t('gobd.from') }} <input v-model="from" type="date" data-testid="datev-from" /></label>
      <label>{{ $t('gobd.to') }} <input v-model="to" type="date" data-testid="datev-to" /></label>
      <button
        class="btn btn-primary"
        :disabled="exporting || !from || !to"
        data-testid="datev-export-button"
        @click="run"
      >{{ exporting ? $t('gobd.exporting') : (desktop ? $t('gobd.exportToFolder') : $t('datev.export.download')) }}</button>
    </div>
    <p v-if="error" class="export-error" role="alert">{{ error }}</p>
    <p v-if="savedPath" class="export-saved" role="status" data-testid="datev-saved">
      {{ $t('gobd.saved', { path: savedPath }) }}
      <button type="button" class="btn btn-small btn-outline" @click="showInFolder(savedPath)">{{ $t('common.showInFolder') }}</button>
    </p>
  </section>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import datevService from '../../services/api/datevService.ts'
import { isDesktopApp, pickFolder, showInFolder } from '../../services/platform/desktopApp.ts'
import { localToday } from '../../utils/dates.ts'
import { saveBlob } from '../../utils/saveDownload.ts'

/**
 * The DATEV export (#73) under Settings → Steuerberater (DATEV): the issued invoices and credit
 * notes and the payments of a period (at most one fiscal year) for the tax adviser: a ZIP with the
 * DATEV Buchungsstapel and the customers' master data, saved as the server sent it. In the desktop
 * app the backend writes it into a folder the user picks.
 */
const props = withDefaults(defineProps<{ api?: typeof datevService }>(), { api: () => datevService })

const { t } = useI18n()
const desktop = isDesktopApp()
const today = localToday()
const from = ref(`${today.slice(0, 4)}-01-01`)
const to = ref(today)
const exporting = ref(false)
const error = ref('')
const savedPath = ref('')
let lastFolder: string | undefined

async function run(): Promise<void> {
  if (from.value > to.value) {
    error.value = t('gobd.datesReversed')
    return
  }
  exporting.value = true
  error.value = ''
  savedPath.value = ''
  try {
    if (desktop) {
      const folder = await pickFolder(lastFolder, t('datev.export.chooseFolder'))
      if (!folder) return
      lastFolder = folder
      savedPath.value = await props.api.exportToFolder(from.value, to.value, folder)
      return
    }
    const file = await props.api.export(from.value, to.value)
    saveBlob(file, `DATEV-Export_${from.value}_${to.value}.zip`)
  } catch (err) {
    error.value = t('gobd.failed', { reason: (err as Error).message })
  } finally {
    exporting.value = false
  }
}
</script>

<style scoped>
.datev-export { display: flex; flex-direction: column; gap: var(--space-3); }
.datev-export h2 { margin: 0; font-size: 1.1em; }
.muted { margin: 0; color: var(--color-text-muted); }
.notice-preview { margin: 0; padding: var(--space-2) var(--space-3); border-left: 3px solid var(--color-warning); background: var(--color-warning-soft); color: var(--color-warning-text); }
.export-row { display: flex; flex-wrap: wrap; gap: 12px 20px; align-items: center; }
.export-row label { display: flex; gap: 6px; align-items: center; }
.export-error { color: var(--color-danger); margin: 0; }
.export-saved { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2) var(--space-3); margin: 0; color: var(--color-success-hover); overflow-wrap: anywhere; }

@media (max-width: 600px) {
  .export-row { align-items: stretch; flex-direction: column; }
  .export-row label { justify-content: space-between; flex-wrap: wrap; }
  .export-row .btn-primary { min-height: 42px; }
}
</style>
