<template>
  <section class="card share-links" data-testid="datev-links">
    <h2>{{ $t('datev.links.title') }}</h2>
    <p class="muted">{{ $t('datev.links.hint') }}</p>

    <form class="link-form" @submit.prevent="create">
      <label>{{ $t('datev.links.validDays') }}
        <input v-model.number="days" type="number" min="1" :max="MAX_DAYS" class="form-control days" data-testid="datev-link-days" />
      </label>
      <label>{{ $t('datev.links.periodFrom') }} <input v-model="periodFrom" type="date" class="form-control" /></label>
      <label>{{ $t('datev.links.periodTo') }} <input v-model="periodTo" type="date" class="form-control" /></label>
      <label class="check"><input v-model="withPin" type="checkbox" data-testid="datev-link-pin" /> {{ $t('datev.links.withPin') }}</label>
      <button type="submit" class="btn btn-primary" :disabled="busy" data-testid="datev-link-create">{{ $t('datev.links.create') }}</button>
    </form>
    <p v-if="error" class="notice-error" role="alert">{{ error }}</p>

    <div v-if="created" class="created" role="status" data-testid="datev-link-created">
      <p class="once">{{ $t('datev.links.shownOnce') }}</p>
      <div class="secret">
        <code data-testid="datev-link-url">{{ created.url }}</code>
        <button type="button" class="btn btn-small btn-outline" @click="copy(created.url)">{{ $t('datev.links.copy') }}</button>
      </div>
      <div v-if="created.pin" class="secret">
        <span>{{ $t('datev.links.pin') }} <code data-testid="datev-link-pin-value">{{ created.pin }}</code></span>
        <button type="button" class="btn btn-small btn-outline" @click="copy(created.pin)">{{ $t('datev.links.copy') }}</button>
      </div>
      <p v-if="created.pin" class="muted">{{ $t('datev.links.pinSeparately') }}</p>
      <button type="button" class="btn btn-small btn-secondary done" @click="created = null">{{ $t('datev.links.done') }}</button>
    </div>

    <ul v-if="links.length" class="link-list">
      <li v-for="link in links" :key="link.id" :data-testid="`datev-link-${link.id}`">
        <div>
          <strong>{{ $t('datev.links.validUntil', { date: formatDateTime(link.expiresAt) }) }}</strong>
          <span v-if="link.locked" class="badge badge-danger">{{ $t('datev.links.locked') }}</span>
          <p class="muted">
            {{ periodText(link) }} · {{ link.pinRequired ? $t('datev.links.withPinShort') : $t('datev.links.withoutPin') }} ·
            {{ link.useCount ? $t('datev.links.used', { count: link.useCount, date: formatDateTime(link.lastUsedAt) }) : $t('datev.links.unused') }}
          </p>
        </div>
        <button type="button" class="btn btn-small btn-danger" @click="revoke(link)">{{ $t('datev.links.revoke') }}</button>
      </li>
    </ul>
    <p v-else class="muted">{{ $t('datev.links.none') }}</p>
  </section>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { DatevShareLinkDto } from '../../api/types.js'
import datevService from '../../services/api/datevService.ts'
import { askConfirm } from '../../composables/useConfirm.ts'
import { showToast } from '../../composables/useToast.ts'
import { formatDate, formatDateTime } from '../../utils/format.ts'

/**
 * Share links for the tax adviser (#73) under Settings → Steuerberater (DATEV): instead of an
 * account, the company hands out a link (14 days by default, at most 90), optionally only for a
 * period and only with a PIN to be given separately. The link and the PIN are shown once; the list
 * shows whether and when the adviser downloaded, and a link can be revoked at any time.
 */
const props = withDefaults(defineProps<{ api?: typeof datevService }>(), { api: () => datevService })

const MAX_DAYS = 90

const { t } = useI18n()
const links = ref<DatevShareLinkDto[]>([])
const days = ref(14)
const periodFrom = ref('')
const periodTo = ref('')
const withPin = ref(false)
const busy = ref(false)
const error = ref('')
const created = ref<{ url: string, pin: string | null } | null>(null)

onMounted(load)

async function load(): Promise<void> {
  try {
    links.value = await props.api.links()
  } catch (err) {
    error.value = t('common.loadFailed', { reason: (err as Error).message })
  }
}

async function create(): Promise<void> {
  busy.value = true
  error.value = ''
  try {
    const link = await props.api.createLink({
      validDays: Number(days.value) || undefined,
      periodFrom: periodFrom.value || undefined,
      periodTo: periodTo.value || undefined,
      withPin: withPin.value
    })
    // the token stays in the fragment: browsers send it neither to the server nor as referrer
    created.value = { url: `${window.location.origin}/datev-link#${link.token}`, pin: link.pin ?? null }
    await load()
  } catch (err) {
    error.value = (err as Error).message
  } finally {
    busy.value = false
  }
}

async function revoke(link: DatevShareLinkDto): Promise<void> {
  if (!(await askConfirm(t('datev.links.confirmRevoke')))) return
  try {
    await props.api.revokeLink(link.id ?? 0)
    showToast(t('datev.links.revoked'), { kind: 'success' })
    await load()
  } catch (err) {
    error.value = (err as Error).message
  }
}

async function copy(text: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text)
    showToast(t('datev.links.copied'), { kind: 'success' })
  } catch {
    showToast(t('datev.links.copyFailed'), { kind: 'error' })
  }
}

function periodText(link: DatevShareLinkDto): string {
  if (!link.periodFrom && !link.periodTo) return t('datev.links.anyPeriod')
  return t('datev.links.period', { from: formatDate(link.periodFrom, '…'), to: formatDate(link.periodTo, '…') })
}
</script>

<style scoped>
.share-links { display: flex; flex-direction: column; gap: var(--space-3); }
h2 { margin: 0; font-size: 1.1em; }
.muted { margin: 0; color: var(--color-text-muted); }
.link-form { display: flex; flex-wrap: wrap; gap: var(--space-2) var(--space-3); align-items: flex-end; }
.link-form label { display: flex; flex-direction: column; gap: var(--space-1); }
.link-form .check { flex-direction: row; align-items: center; gap: var(--space-2); }
.days { width: 6rem; }
.notice-error { margin: 0; color: var(--color-danger); }
.created { display: flex; flex-direction: column; gap: var(--space-2); padding: var(--space-3); border-left: 3px solid var(--color-warning); background: var(--color-warning-soft); }
.once { margin: 0; font-weight: var(--font-weight-medium); color: var(--color-warning-text); }
.secret { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); }
.secret code { overflow-wrap: anywhere; }
.done { align-self: flex-start; }
.link-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--space-2); }
.link-list li { display: flex; justify-content: space-between; align-items: center; gap: var(--space-3); padding: var(--space-2) 0; border-bottom: 1px solid var(--color-border); }

@media (max-width: 600px) {
  .link-form { flex-direction: column; align-items: stretch; }
  .link-list li { flex-direction: column; align-items: stretch; }
}
</style>
