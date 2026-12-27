<template>
  <section v-if="allowed" class="settings-section" data-testid="company-import">
    <div class="card import-panel">
      <h3 class="import-heading">{{ $t('companyImport.heading') }}</h3>
      <p class="import-description">{{ $t('companyImport.description') }}</p>
      <div class="import-row">
        <input type="file" accept=".zip,.enc,application/zip,application/octet-stream" data-testid="company-import-file" @change="choose" />
        <label v-if="encrypted">
          {{ $t('companyImport.password') }}
          <input v-model="password" type="password" autocomplete="off" class="form-control" data-testid="company-import-password" />
        </label>
        <button class="btn btn-secondary" :disabled="!file || importing || (encrypted && !password)" data-testid="company-import-button" @click="run">
          {{ importing ? $t('companyImport.importing') : $t('companyImport.import') }}
        </button>
      </div>
      <p v-if="error" class="import-error" role="alert">{{ error }}</p>
      <p v-if="done" class="import-done" role="status" data-testid="company-import-done">{{ done }}</p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import companyExport, { isEncryptedExport } from '../../services/api/companyExportService.ts'
import { askConfirm } from '../../composables/useConfirm.ts'
import { tenantWritable } from '../../services/platform/session.js'
import { canActAsOwner } from '../../utils/roles.ts'

/**
 * Taking a company export over (#17, #76) under Settings → Daten & Export: into this company,
 * which must still be empty (a new desktop installation, a fresh server, a company just created in
 * SaaS). An encrypted export asks for its password. After the import the app reloads, so every
 * screen shows the company it took over. In SaaS only the owner sees it.
 */
const props = withDefaults(
  defineProps<{ api?: typeof companyExport, reload?: () => void }>(),
  { api: () => companyExport, reload: () => () => window.location.reload() }
)

const { t } = useI18n()
const allowed = computed(() => tenantWritable() && (canActAsOwner()))
const file = ref<File | null>(null)
const encrypted = ref(false)
const password = ref('')
const importing = ref(false)
const error = ref('')
const done = ref('')

async function choose(event: Event): Promise<void> {
  const chosen = (event.target as HTMLInputElement).files?.[0] ?? null
  file.value = chosen
  error.value = ''
  done.value = ''
  encrypted.value = chosen ? await isEncryptedExport(chosen) : false
}

async function run(): Promise<void> {
  if (!file.value) return
  const agreed = await askConfirm({ message: t('companyImport.confirm'), confirmLabel: t('companyImport.import') })
  if (!agreed) return
  importing.value = true
  error.value = ''
  try {
    const report = await props.api.importFile(file.value, encrypted.value ? password.value : '')
    const documents = report.rows.invoice ?? 0
    done.value = t('companyImport.done', { documents, customers: report.rows.customer ?? 0 })
    setTimeout(props.reload, 1500)
  } catch (err) {
    error.value = t('companyImport.failed', { reason: (err as Error).message })
  } finally {
    importing.value = false
  }
}
</script>

<style scoped>
.import-heading { margin: 0 0 var(--space-2); font-size: 1rem; }
.import-description { margin: 0 0 12px; color: var(--color-text-muted); font-size: 0.95em; }
.import-row { display: flex; flex-wrap: wrap; gap: var(--space-3); align-items: flex-end; }
.import-row label { display: flex; flex-direction: column; gap: var(--space-1); }
.import-error { color: var(--color-danger); margin: 10px 0 0; }
.import-done { color: var(--color-success-hover); margin: 10px 0 0; }
</style>
