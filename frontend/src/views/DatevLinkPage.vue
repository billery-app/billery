<template>
  <main class="datev-link-page">
    <div class="card">
      <h1>{{ $t('datevLink.title') }}</h1>
      <p v-if="loading" class="muted">{{ $t('datevLink.loading') }}</p>
      <p v-else-if="fatal" class="notice-error" role="alert" data-testid="datev-link-error">{{ fatal }}</p>
      <form v-else-if="askPin" class="pin-form" data-testid="link-pin-step" @submit.prevent="unlock">
        <p class="muted">{{ $t('datevLink.pinFirst') }}</p>
        <label>{{ $t('datevLink.pin') }}
          <input v-model.trim="pin" inputmode="numeric" autocomplete="one-time-code" maxlength="6" class="form-control pin" required data-testid="link-pin" />
        </label>
        <p v-if="error" class="notice-error" role="alert">{{ error }}</p>
        <button type="submit" class="btn btn-primary" :disabled="busy" data-testid="link-unlock">{{ $t('datevLink.unlock') }}</button>
      </form>
      <template v-else-if="info">
        <p class="company" data-testid="datev-link-company">{{ info.companyName }}</p>
        <p class="muted">
          {{ $t('datevLink.validUntil', { date: formatDateTime(info.expiresAt) }) }}
          <template v-if="info.periodFrom || info.periodTo"> · {{ $t('datevLink.period', { from: formatDate(info.periodFrom, '…'), to: formatDate(info.periodTo, '…') }) }}</template>
        </p>
        <p class="muted">{{ $t('datevLink.hint') }}</p>

        <form class="link-form" @submit.prevent="download">
          <div class="grid">
            <label>{{ $t('datev.settings.consultantNumber') }}
              <input v-model.number="settings.consultantNumber" type="number" min="1001" max="9999999" class="form-control" required data-testid="link-consultant" />
            </label>
            <label>{{ $t('datev.settings.clientNumber') }}
              <input v-model.number="settings.clientNumber" type="number" min="1" max="99999" class="form-control" required data-testid="link-client" />
            </label>
            <label>{{ $t('datev.settings.fiscalYearStart') }}
              <select v-model.number="settings.fiscalYearStartMonth" class="form-control">
                <option v-for="month in 12" :key="month" :value="month">{{ monthName(month) }}</option>
              </select>
            </label>
            <label>{{ $t('datev.settings.accountLength') }}
              <input v-model.number="settings.accountLength" type="number" min="4" max="8" class="form-control" />
            </label>
            <label>{{ $t('datev.settings.chart') }}
              <select v-model="settings.chartOfAccounts" class="form-control" @change="suggestDatevAccounts(settings, settings.chartOfAccounts)">
                <option v-for="chart in DATEV_CHARTS" :key="chart" :value="chart">{{ chart }}</option>
              </select>
            </label>
            <label>{{ $t('gobd.from') }} <input v-model="from" type="date" class="form-control" required /></label>
            <label>{{ $t('gobd.to') }} <input v-model="to" type="date" class="form-control" required /></label>
          </div>
          <details>
            <summary>{{ $t('datevLink.accounts') }}</summary>
            <div class="grid">
              <label v-for="account in DATEV_ACCOUNTS" :key="account">{{ $t(`datev.settings.accounts.${account}`) }}
                <input v-model.trim="settings[account]" inputmode="numeric" class="form-control" />
              </label>
            </div>
          </details>
          <p class="muted">{{ $t('datevLink.notStored') }}</p>
          <p v-if="error" class="notice-error" role="alert">{{ error }}</p>
          <button type="submit" class="btn btn-primary" :disabled="busy" data-testid="link-download">{{ busy ? $t('gobd.exporting') : $t('datevLink.download') }}</button>
        </form>
      </template>
    </div>
  </main>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { DatevLinkInfo, DatevSettingsDto } from '../api/types.js'
import { datevLink } from '../services/api/datevService.ts'
import { DATEV_ACCOUNTS, DATEV_CHARTS, suggestDatevAccounts } from '../utils/datevAccounts.ts'
import { formatDate, formatDateTime } from '../utils/format.ts'
import { localToday } from '../utils/dates.ts'
import { saveBlob } from '../utils/saveDownload.ts'

/**
 * The tax adviser's page of a share link (#73), started outside the app (`main.js`): no sign-in, no
 * navigation, no company data beyond the company's name. The token is the URL fragment (never sent
 * to the server); the adviser enters their own consultant and client number and the accounts for
 * this one download, which Billery does not store, and gets the ZIP with Buchungsstapel and
 * customer master data. A link with PIN shows nothing but the PIN field until the right PIN is
 * entered (the server reveals nothing before). Status 404 / 410 mean the link is gone or locked:
 * then only the message.
 */
const props = withDefaults(defineProps<{ api?: typeof datevLink, token?: string }>(), {
  api: () => datevLink,
  token: () => window.location.hash.replace(/^#/, '')
})

const { locale } = useI18n()
const info = ref<DatevLinkInfo | null>(null)
/** A link with PIN before the right PIN: only the PIN field. */
const askPin = ref(false)
const loading = ref(true)
const fatal = ref('')
const error = ref('')
const busy = ref(false)
const pin = ref('')
const year = localToday().slice(0, 4)
const from = ref(`${year}-01-01`)
const to = ref(`${year}-12-31`)
const settings = reactive<DatevSettingsDto>({ fiscalYearStartMonth: 1, accountLength: 4, chartOfAccounts: 'SKR03' })
suggestDatevAccounts(settings, 'SKR03')

onMounted(async () => {
  try {
    const first = await props.api.info(props.token)
    if (first.pinRequired && !first.companyName) {
      askPin.value = true
    } else {
      show(first)
    }
  } catch (err) {
    fatal.value = (err as Error).message
  } finally {
    loading.value = false
  }
})

/** The link's details, once the server shows them. */
function show(details: DatevLinkInfo): void {
  info.value = details
  if (details.periodFrom) from.value = details.periodFrom
  if (details.periodTo) to.value = details.periodTo
}

/** The PIN step: the server checks the PIN (a wrong one counts toward the lock). */
async function unlock(): Promise<void> {
  busy.value = true
  error.value = ''
  try {
    show(await props.api.info(props.token, pin.value))
    askPin.value = false
  } catch (err) {
    refused(err)
  } finally {
    busy.value = false
  }
}

/** A refusal: gone or locked ends the page, anything else is shown above the button. */
function refused(err: unknown): void {
  const status = (err as { status?: number }).status
  if (status === 404 || status === 410) {
    fatal.value = (err as Error).message
  } else {
    error.value = (err as Error).message
  }
}

function monthName(month: number): string {
  return new Date(2026, month - 1, 1).toLocaleString(locale.value, { month: 'long' })
}

async function download(): Promise<void> {
  busy.value = true
  error.value = ''
  try {
    const zip = await props.api.export(props.token, { pin: pin.value || undefined, from: from.value, to: to.value, settings })
    saveBlob(zip, `DATEV-Export_${from.value}_${to.value}.zip`)
  } catch (err) {
    refused(err)
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.datev-link-page { max-width: 760px; margin: var(--space-6, 48px) auto; padding: 0 16px; }
.card { display: flex; flex-direction: column; gap: var(--space-3); }
h1 { margin: 0; font-size: 1.4em; }
.company { margin: 0; font-size: 1.1em; font-weight: var(--font-weight-medium); }
.muted { margin: 0; color: var(--color-text-muted); }
.notice-error { margin: 0; color: var(--color-danger); }
.link-form { display: flex; flex-direction: column; gap: var(--space-3); }
.grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr)); gap: var(--space-3); }
.grid label { display: flex; flex-direction: column; gap: var(--space-1); font-weight: var(--font-weight-medium); }
details summary { cursor: pointer; margin-bottom: var(--space-2); }
.btn-primary { align-self: flex-start; }
.pin-form { display: flex; flex-direction: column; gap: var(--space-3); }
.pin-form label { display: flex; flex-direction: column; gap: var(--space-1); font-weight: var(--font-weight-medium); }
.pin { max-width: 10rem; letter-spacing: 0.2em; }
</style>
