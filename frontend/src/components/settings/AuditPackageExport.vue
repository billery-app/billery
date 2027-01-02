<template>
  <section v-if="allowed" class="settings-section">
    <div class="card audit-panel">
      <h3>{{ t('auditExport.heading') }}</h3>
      <p>{{ t('auditExport.description') }}</p>
      <div class="audit-row">
        <label>{{ t('auditExport.format') }}
          <select v-model="format" data-testid="procedure-format">
            <option value="docx">{{ t('auditExport.docx') }}</option>
            <option value="odt">{{ t('auditExport.odt') }}</option>
          </select>
        </label>
        <button v-if="singleAllowed" type="button" class="btn btn-outline" data-testid="procedure-doc-button" :disabled="busy" @click="run('procedure')">
          {{ t('auditExport.single') }}
        </button>
      </div>
      <div class="audit-row">
        <label>{{ t('gobd.from') }} <input v-model="from" type="date" data-testid="audit-from" /></label>
        <label>{{ t('gobd.to') }} <input v-model="to" type="date" data-testid="audit-to" /></label>
        <label><input v-model="documents" type="checkbox" /> {{ t('gobd.withFiles') }}</label>
        <button type="button" class="btn btn-primary" data-testid="audit-package-button" :disabled="busy || !from || !to" @click="run('audit')">
          {{ t('auditExport.title') }}
        </button>
      </div>
      <p v-if="busy" role="status">{{ t('gobd.exporting') }}</p>
      <p v-if="error" class="audit-error" role="alert">{{ error }}</p>
      <p v-if="saved" role="status" :data-testid="saved.kind + '-saved'">
        {{ t('gobd.saved', { path: saved.path }) }}
        <button type="button" class="btn btn-small btn-outline" @click="showInFolder(saved.path)">{{ t('common.showInFolder') }}</button>
      </p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { downloadAudit, saveAudit, type AuditRequest } from '../../services/api/auditExport.ts'
import { isCompleteZip } from '../../services/api/exportService.js'
import { isDesktopApp, pickFolder, showInFolder } from '../../services/platform/desktopApp.ts'
import { localToday } from '../../utils/dates.ts'
import { canExportAuditPackage, canManage } from '../../utils/roles.ts'
import { saveBlob } from '../../utils/saveDownload.ts'

type Kind = 'audit' | 'procedure'
const { t } = useI18n()
const allowed = computed(canExportAuditPackage)
/** The document on its own stays with the managers; the tax adviser gets it in the package. */
const singleAllowed = computed(canManage)
const today = new Date()
const from = ref(today.getFullYear() + '-01-01')
const to = ref(localToday(today))
const documents = ref(true)
const format = ref<AuditRequest['format']>('docx')
const error = ref('')
const busy = ref(false)
const saved = ref<{ kind: Kind, path: string } | null>(null)
let lastFolder: string | null = null

/** Capture the period and format once so edits during download cannot rename the file. */
async function run(kind: Kind) {
  saved.value = null
  error.value = ''
  const request: AuditRequest = { format: format.value }
  let filename = 'Verfahrensdokumentation.' + request.format
  if (kind === 'audit') {
    if (from.value > to.value) {
      error.value = t('gobd.datesReversed')
      return
    }
    Object.assign(request, { from: from.value, to: to.value, documents: documents.value })
    filename = `Betriebspruefung_${from.value}_${to.value}.zip`
  }
  busy.value = true
  try {
    if (isDesktopApp()) {
      const folder = await pickFolder(lastFolder, t('gobd.chooseFolder'))
      if (!folder) return
      lastFolder = folder
      saved.value = { kind, path: await saveAudit(request, folder) }
      return
    }
    const blob = await downloadAudit(request)
    if (await isCompleteZip(blob)) saveBlob(blob, filename)
    else error.value = t('gobd.incomplete')
  } catch (err) {
    error.value = t('gobd.failed', { reason: err instanceof Error ? err.message : String(err) })
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.audit-panel { margin-top: var(--space-4); display: grid; gap: var(--space-3); overflow-wrap: anywhere; }
.audit-panel h3, .audit-panel p { margin: 0; }
.audit-row, .audit-row label { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2) var(--space-3); }
.audit-error { color: var(--color-danger); }
</style>
