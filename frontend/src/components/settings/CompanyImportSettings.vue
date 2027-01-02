<template>
  <section v-if="allowed" class="settings-section" data-testid="company-import">
    <div class="card import-panel">
      <h3 class="import-heading">{{ $t('companyImport.heading') }}</h3>
      <p class="import-description">{{ $t(isSaas() ? 'companyImport.saasDescription' : 'companyImport.description') }}</p>
      <label v-if="isSaas() && session.legal.termsUrl" class="consent">
        <input v-model="acceptTerms" type="checkbox" data-testid="company-import-accept-terms" />
        <i18n-t keypath="noTenant.acceptTerms" tag="span" scope="global">
          <template #terms><a :href="session.legal.termsUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.terms') }}</a></template>
          <template #version>{{ session.legal.termsVersion }}</template>
        </i18n-t>
      </label>
      <label v-if="isSaas() && session.legal.dpaUrl" class="consent">
        <input v-model="acceptDpa" type="checkbox" data-testid="company-import-accept-dpa" />
        <i18n-t keypath="noTenant.acceptDpa" tag="span" scope="global">
          <template #dpa><a :href="session.legal.dpaUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.dpa') }}</a></template>
          <template #version>{{ session.legal.dpaVersion }}</template>
        </i18n-t>
      </label>
      <div class="import-row">
        <input type="file" accept=".zip,.enc,application/zip,application/octet-stream" data-testid="company-import-file" @change="choose" />
        <label v-if="encrypted">
          {{ $t('companyImport.password') }}
          <input v-model="password" type="password" autocomplete="off" class="form-control" data-testid="company-import-password" />
        </label>
        <button class="btn btn-secondary" :disabled="!file || importing || done.length > 0 || !accepted || (encrypted && !password)" data-testid="company-import-button" @click="run">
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
import { openTenant } from '../../services/platform/authService.js'
import { isSaas, session, tenantWritable } from '../../services/platform/session.js'
import { canActAsOwner } from '../../utils/roles.ts'

/** SaaS owners open the destination returned by the import (#172). */
const props = withDefaults(
  defineProps<{ api?: typeof companyExport, reload?: () => void }>(),
  { api: () => companyExport, reload: () => () => window.location.reload() }
)

const { t } = useI18n()
const allowed = computed(() => tenantWritable() && canActAsOwner())
const acceptTerms = ref(false)
const acceptDpa = ref(false)
const accepted = computed(() => !isSaas() || (
  (!session.legal.termsUrl || acceptTerms.value) && (!session.legal.dpaUrl || acceptDpa.value)
))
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
  if (!file.value || !accepted.value || importing.value) return
  const agreed = await askConfirm({ message: t(isSaas() ? 'companyImport.saasConfirm' : 'companyImport.confirm'), confirmLabel: t('companyImport.import') })
  if (!agreed) return
  importing.value = true
  error.value = ''
  try {
    const secret = encrypted.value ? password.value : ''
    const report = isSaas()
      ? await props.api.importFile(file.value, secret, {
          termsVersion: session.legal.termsUrl ? session.legal.termsVersion : undefined,
          dpaVersion: session.legal.dpaUrl ? session.legal.dpaVersion : undefined
        })
      : await props.api.importFile(file.value, secret)
    const documents = report.rows.invoice ?? 0
    done.value = t('companyImport.done', { documents, customers: report.rows.customer ?? 0 })
    setTimeout(isSaas() ? () => openTenant(report.tenantId) : props.reload, 1500)
  } catch (err) {
    error.value = t('companyImport.failed', { reason: (err as Error).message })
  } finally {
    importing.value = false
  }
}
</script>

<style scoped>
.consent { display: flex; gap: var(--space-2); margin-bottom: var(--space-2); }
.import-heading { margin: 0 0 var(--space-2); font-size: 1rem; }
.import-description { margin: 0 0 12px; color: var(--color-text-muted); font-size: 0.95em; }
.import-row { display: flex; flex-wrap: wrap; gap: var(--space-3); align-items: flex-end; }
.import-row label { display: flex; flex-direction: column; gap: var(--space-1); }
.import-error { color: var(--color-danger); margin: 10px 0 0; }
.import-done { color: var(--color-success-hover); margin: 10px 0 0; }
</style>
