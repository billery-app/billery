<template>
  <section v-if="allowed" class="settings-section" data-testid="company-export">
    <div class="card export-panel">
      <h3 class="export-heading">{{ $t('companyExport.heading') }}</h3>
      <p class="export-description">{{ $t('companyExport.description') }}</p>
      <div class="export-password">
        <label>
          {{ $t('companyExport.password') }}
          <input v-model="password" type="password" autocomplete="new-password" class="form-control" data-testid="company-export-password" />
        </label>
        <label v-if="password">
          {{ $t('companyExport.passwordRepeat') }}
          <input v-model="repeat" type="password" autocomplete="new-password" class="form-control" data-testid="company-export-repeat" />
        </label>
        <p class="export-hint">{{ $t('companyExport.passwordHint') }}</p>
      </div>
      <div>
        <button class="btn btn-secondary" :disabled="exporting" data-testid="company-export-button" @click="run">
          {{ exporting ? $t('companyExport.exporting') : (desktop ? $t('companyExport.toFolder') : $t('companyExport.download')) }}
        </button>
      </div>
      <p v-if="error" class="export-error" role="alert">{{ error }}</p>
      <p v-if="savedPath" class="export-saved" role="status" data-testid="company-export-saved">
        {{ $t('gobd.saved', { path: savedPath }) }}
        <button type="button" class="btn btn-small btn-outline" @click="showInFolder(savedPath)">{{ $t('common.showInFolder') }}</button>
      </p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import companyExport from '../../services/api/companyExportService.ts'
import { isCompleteZip } from '../../services/api/exportService.js'
import { isDesktopApp, pickFolder, showInFolder } from '../../services/platform/desktopApp.ts'
import { activeRole, isSaas } from '../../services/platform/session.js'
import { localToday } from '../../utils/dates.ts'
import { saveBlob } from '../../utils/saveDownload.ts'

/**
 * The company export (#17, #76) under Settings → Daten & Export: everything the company holds,
 * in one ZIP that another Billery (desktop, self-host or SaaS) can take over. The server streams
 * it; a download that broke off on the way is not saved. In SaaS only the owner sees it.
 */
const props = withDefaults(defineProps<{ api?: typeof companyExport }>(), { api: () => companyExport })

const { t } = useI18n()
const desktop = isDesktopApp()
const allowed = computed(() => !isSaas() || activeRole() === 'OWNER')
const exporting = ref(false)
const error = ref('')
const savedPath = ref('')
const password = ref('')
const repeat = ref('')
let lastFolder: string | undefined

async function run(): Promise<void> {
  if (password.value && password.value !== repeat.value) {
    error.value = t('companyExport.passwordMismatch')
    return
  }
  exporting.value = true
  error.value = ''
  savedPath.value = ''
  try {
    if (desktop) {
      const folder = await pickFolder(lastFolder, t('gobd.chooseFolder'))
      if (!folder) return
      lastFolder = folder
      savedPath.value = await props.api.toFolder(folder, password.value)
      return
    }
    const file = await props.api.download(password.value)
    // an unencrypted export must end with its ZIP directory; an encrypted one is checked when it
    // is opened (its last chunk is sealed only when the export was complete)
    if (!password.value && !(await isCompleteZip(file))) {
      error.value = t('companyExport.incomplete')
      return
    }
    saveBlob(file, `Billery-Firmenexport_${localToday()}${password.value ? '.zip.enc' : '.zip'}`)
  } catch (err) {
    error.value = t('companyExport.failed', { reason: (err as Error).message })
  } finally {
    exporting.value = false
  }
}
</script>

<style scoped>
.export-heading { margin: 0 0 var(--space-2); font-size: 1rem; }
.export-description { margin: 0 0 12px; color: var(--color-text-muted); font-size: 0.95em; }
.export-error { color: var(--color-danger); margin: 10px 0 0; }
.export-password { display: flex; flex-wrap: wrap; gap: var(--space-2) var(--space-4); align-items: flex-end; margin-bottom: var(--space-3); }
.export-password label { display: flex; flex-direction: column; gap: var(--space-1); }
.export-hint { flex-basis: 100%; margin: 0; color: var(--color-text-muted); font-size: var(--font-size-sm); }
.export-saved {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  margin: 10px 0 0;
  color: var(--color-success-hover);
  overflow-wrap: anywhere;
}
</style>
