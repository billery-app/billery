<template>
  <div class="datev-settings">
    <section class="card" data-testid="datev-settings">
      <h2>{{ $t('datev.settings.title') }}</h2>
      <p class="muted">{{ $t('datev.settings.hint') }}</p>
      <p v-if="loadError" class="notice-error" role="alert">{{ loadError }}</p>
      <form v-else-if="form" class="datev-form" @submit.prevent="save">
        <fieldset :disabled="!canEdit">
          <div class="field-grid">
            <div class="form-group">
              <label for="datev-consultant">{{ $t('datev.settings.consultantNumber') }}</label>
              <input id="datev-consultant" v-model.number="form.consultantNumber" class="form-control" type="number" min="1001" max="9999999" data-testid="datev-consultant" />
            </div>
            <div class="form-group">
              <label for="datev-client">{{ $t('datev.settings.clientNumber') }}</label>
              <input id="datev-client" v-model.number="form.clientNumber" class="form-control" type="number" min="1" max="99999" data-testid="datev-client" />
            </div>
            <div class="form-group">
              <label for="datev-fiscal-year">{{ $t('datev.settings.fiscalYearStart') }}</label>
              <select id="datev-fiscal-year" v-model.number="form.fiscalYearStartMonth" class="form-control">
                <option v-for="month in 12" :key="month" :value="month">{{ monthName(month) }}</option>
              </select>
            </div>
            <div class="form-group">
              <label for="datev-length">{{ $t('datev.settings.accountLength') }}</label>
              <input id="datev-length" v-model.number="form.accountLength" class="form-control" type="number" min="4" max="8" />
            </div>
            <div class="form-group">
              <label for="datev-chart">{{ $t('datev.settings.chart') }}</label>
              <select id="datev-chart" v-model="form.chartOfAccounts" class="form-control" @change="suggestAccounts">
                <option v-for="chart in CHARTS" :key="chart" :value="chart">{{ chart }}</option>
              </select>
            </div>
          </div>
          <h3>{{ $t('datev.settings.revenueAccounts') }}</h3>
          <div class="field-grid">
            <div v-for="account in ACCOUNTS" :key="account" class="form-group">
              <label :for="`datev-${account}`">{{ $t(`datev.settings.accounts.${account}`) }}</label>
              <input :id="`datev-${account}`" v-model.trim="form[account]" class="form-control" inputmode="numeric" />
            </div>
          </div>
        </fieldset>
        <p v-if="!canEdit" class="muted">{{ $t('datev.settings.managersOnly') }}</p>
        <p v-if="error" class="notice-error" role="alert">{{ error }}</p>
        <div v-if="canEdit" class="form-actions">
          <button type="submit" class="btn btn-primary" :disabled="busy" data-testid="datev-save">{{ $t('common.save') }}</button>
        </div>
      </form>
    </section>
    <DatevExport />
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { DatevSettingsDto } from '../../api/types.js'
import datevService from '../../services/api/datevService.ts'
import { activeRole, isSaas } from '../../services/platform/session.js'
import { showToast } from '../../composables/useToast.ts'
import DatevExport from './DatevExport.vue'

/**
 * Settings → Steuerberater (DATEV) (#73): consultant and client number, fiscal year, G/L account
 * length and the chart of accounts with the revenue account of each tax case, then the export. The
 * revenue accounts start as the suggestions of SKR03 / SKR04; switching the chart puts in its
 * suggestions again. In SaaS the owners and administrators change the settings; everyone exports.
 */
const props = withDefaults(defineProps<{ api?: typeof datevService }>(), { api: () => datevService })

type AccountKey = 'revenueStandard19' | 'revenueStandard7' | 'revenueReverseCharge' | 'revenueTaxExempt' | 'revenueSmallBusiness'

/** The revenue accounts per tax case, in the order of the form. */
const ACCOUNTS: readonly AccountKey[] = ['revenueStandard19', 'revenueStandard7', 'revenueReverseCharge', 'revenueTaxExempt', 'revenueSmallBusiness']

/** The suggestions of DATEV's charts (as `DatevSettingsService.SUGGESTED`). */
const SUGGESTED: Record<string, readonly string[]> = {
  SKR03: ['8400', '8300', '8337', '8100', '8192'],
  SKR04: ['4400', '4300', '4337', '4100', '4184']
}

/** DATEV's standard charts; their names are the same in every language. */
const CHARTS = Object.keys(SUGGESTED)

const { t, locale } = useI18n()
const canEdit = !isSaas() || ['OWNER', 'ADMIN'].includes(activeRole())
const form = ref<DatevSettingsDto | null>(null)
const busy = ref(false)
const error = ref('')
const loadError = ref('')

onMounted(async () => {
  try {
    form.value = await props.api.settings()
  } catch (err) {
    loadError.value = t('common.loadFailed', { reason: (err as Error).message })
  }
})

function monthName(month: number): string {
  return new Date(2026, month - 1, 1).toLocaleString(locale.value, { month: 'long' })
}

/** A new chart: its suggested revenue accounts. */
function suggestAccounts(): void {
  const current = form.value
  const suggested = current && SUGGESTED[current.chartOfAccounts ?? 'SKR03']
  if (!current || !suggested) return
  ACCOUNTS.forEach((account, i) => { current[account] = suggested[i] })
}

async function save(): Promise<void> {
  if (!form.value) return
  busy.value = true
  error.value = ''
  try {
    const empty = (value: unknown) => (value === '' ? undefined : value) as number | undefined
    form.value = await props.api.saveSettings({
      ...form.value,
      consultantNumber: empty(form.value.consultantNumber),
      clientNumber: empty(form.value.clientNumber)
    })
    showToast(t('datev.settings.saved'), { kind: 'success' })
  } catch (err) {
    error.value = (err as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.datev-settings { display: flex; flex-direction: column; gap: var(--space-4); }
.card { display: flex; flex-direction: column; gap: var(--space-3); }
h2 { margin: 0; font-size: 1.1em; }
h3 { margin: var(--space-3) 0 var(--space-2); font-size: 1em; }
fieldset { border: 0; padding: 0; margin: 0; min-width: 0; }
.datev-form { display: flex; flex-direction: column; gap: var(--space-3); }
.field-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr)); gap: var(--space-3); }
.form-group { display: flex; flex-direction: column; gap: var(--space-1); margin: 0; }
.form-group label { font-weight: var(--font-weight-medium); color: var(--color-text); }
.form-actions { display: flex; justify-content: flex-end; }
.muted { margin: 0; color: var(--color-text-muted); }
.notice-error { margin: 0; color: var(--color-danger); }
</style>
