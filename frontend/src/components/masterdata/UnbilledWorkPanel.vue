<template>
  <section class="card unbilled-panel" data-testid="unbilled-panel">
    <div class="panel-header">
      <h2>{{ $t('unbilled.title') }}</h2>
      <button v-if="tenantWritable()" type="button" class="btn btn-secondary btn-small" data-testid="unbilled-add" @click="editing = {}">{{ $t('unbilled.add') }}</button>
    </div>
    <p class="hint">{{ $t('unbilled.hint') }}</p>
    <div v-if="error" class="error" role="alert">{{ error }}</div>
    <form v-if="tenantWritable()" class="timer-start" @submit.prevent="start">
      <select v-model="timerService" :aria-label="$t('unbilled.timerService')" data-testid="timer-service">
        <option :value="null">{{ $t('unbilled.timerFree') }}</option>
        <option v-for="entry in services" :key="entry.id" :value="entry.id">{{ entry.name }}</option>
      </select>
      <input v-if="timerService === null" v-model="timerName" :placeholder="$t('unbilled.timerName')" data-testid="timer-name" />
      <button type="submit" class="btn btn-primary btn-small" :disabled="busy || (timerService === null && !timerName.trim())" data-testid="timer-start">
        {{ $t('unbilled.timerStart') }}
      </button>
    </form>
    <UnbilledItemForm v-if="tenantWritable() && editing" :key="editing.id ?? 'new'" :item="editing" :customer-id="customerId" :articles="articles" :services="services" @cancel="editing = null" @saved="saved" />
    <ul class="rows">
      <li v-for="row in running" :key="row.id" class="row running" data-testid="timer-running">
        <span class="row-name">⏱ {{ row.itemName }}</span>
        <span class="row-meta">{{ $t('unbilled.since', { time: formatDateTime(row.timerStartedAt) }) }}</span>
        <button v-if="tenantWritable()" type="button" class="btn btn-primary btn-small" :disabled="busy" data-testid="timer-stop" @click="stop(row)">{{ $t('unbilled.timerStop') }}</button>
      </li>
      <li v-for="row in open" :key="row.id" class="row" data-testid="unbilled-row">
        <span class="row-name">{{ row.itemName }}</span>
        <span class="row-meta">{{ formatNumber(row.quantity) }} {{ row.unit }} × {{ formatCurrency(row.unitPrice) }} · {{ formatDate(row.workDate) }}</span>
        <span v-if="tenantWritable()" class="row-actions">
          <button type="button" class="btn btn-secondary btn-small" @click="editing = row">{{ $t('common.edit') }}</button>
          <button type="button" class="btn btn-danger btn-small" :disabled="busy" data-testid="unbilled-delete" @click="remove(row)">{{ $t('common.delete') }}</button>
        </span>
      </li>
    </ul>
    <p v-if="!loading && !open.length && !running.length" class="empty-state">{{ $t('unbilled.none') }}</p>
    <button v-if="open.length < openTotal" type="button" class="btn btn-secondary btn-small" :disabled="loading" @click="loadOpen(page + 1)">
      {{ $t('customerDetail.loadMore') }}
    </button>
  </section>
</template>

<script setup lang="ts">
import { tenantWritable } from '../../services/platform/session.js'
/**
 * The customer card's unbilled work (offene Posten): running timers with their stop button, the
 * work ready to bill a page at a time, and noting new work by hand or by starting a timer. The
 * invoice editor takes the open rows over ("Offene Posten übernehmen").
 */
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { UnbilledItemDto } from '@/api/types.js'
import type { CatalogArticleLike, CatalogServiceLike } from '../../utils/documents/formItems.ts'
import articleAPI from '../../services/api/articleService.js'
import unbilledAPI from '../../services/api/unbilledService.ts'
import { askConfirm } from '../../composables/useConfirm.ts'
import { showToast } from '../../composables/useToast.ts'
import { formatCurrency, formatDate, formatDateTime, formatNumber } from '../../utils/format.ts'
import UnbilledItemForm from './UnbilledItemForm.vue'

const props = defineProps<{ customerId: number }>()

const PAGE_SIZE = 20
/** Running timers are few; more than this many at once is not a working day. */
const MAX_RUNNING = 50

const { t } = useI18n()
const articles = ref<CatalogArticleLike[]>([])
const services = ref<CatalogServiceLike[]>([])
const running = ref<UnbilledItemDto[]>([])
const open = ref<UnbilledItemDto[]>([])
const openTotal = ref(0)
const page = ref(0)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const editing = ref<UnbilledItemDto | null>(null)
const timerService = ref<number | null>(null)
const timerName = ref('')

function reason(err: unknown): string {
  return err instanceof Error ? err.message : String(err)
}

/** Page 0 replaces the open rows, a later page is appended. */
async function loadOpen(next: number) {
  loading.value = true
  try {
    const result = await unbilledAPI.list(props.customerId, 'open', next, PAGE_SIZE)
    open.value = next === 0 ? result.items ?? [] : [...open.value, ...(result.items ?? [])]
    openTotal.value = result.total ?? 0
    page.value = next
  } catch (err) {
    error.value = t('common.loadFailed', { reason: reason(err) })
  } finally {
    loading.value = false
  }
}

async function loadRunning() {
  running.value = (await unbilledAPI.list(props.customerId, 'running', 0, MAX_RUNNING)).items ?? []
}

/** Runs one change and reloads what it touched; a failure is shown as a notice. */
async function change(action: () => Promise<unknown>, failed: string) {
  busy.value = true
  try {
    await action()
    await Promise.all([loadRunning(), loadOpen(0)])
  } catch (err) {
    showToast(t(failed, { reason: reason(err) }), { kind: 'error' })
  } finally {
    busy.value = false
  }
}

function start() {
  return change(async () => {
    await unbilledAPI.startTimer(props.customerId, timerService.value, timerService.value === null ? timerName.value.trim() : null)
    timerName.value = ''
  }, 'unbilled.saveFailed')
}

function stop(row: UnbilledItemDto) {
  return change(() => unbilledAPI.stopTimer(Number(row.id)), 'unbilled.saveFailed')
}

async function remove(row: UnbilledItemDto) {
  if (!await askConfirm({ message: t('unbilled.deleteQuestion', { name: row.itemName }), confirmLabel: t('common.delete') })) return
  await change(() => unbilledAPI.remove(Number(row.id)), 'unbilled.deleteFailed')
}

async function saved() {
  editing.value = null
  await loadOpen(0)
}

onMounted(async () => {
  try {
    const [articleResponse, serviceResponse] = await Promise.all([articleAPI.getArticles(), articleAPI.getServices(), loadRunning()])
    articles.value = articleResponse.data
    services.value = serviceResponse.data
  } catch (err) {
    error.value = t('common.loadFailed', { reason: reason(err) })
  }
  await loadOpen(0)
})
</script>

<style scoped>
.unbilled-panel { margin-bottom: var(--space-4); }
.panel-header { display: flex; justify-content: space-between; align-items: center; gap: var(--space-2); }
.hint { color: var(--color-text-muted); font-size: var(--font-size-sm); margin: 0 0 var(--space-2); }
.timer-start { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-2); }
.rows { list-style: none; padding: 0; margin: 0; }
.row { display: flex; flex-wrap: wrap; gap: var(--space-2); align-items: center; padding: 6px 0; border-bottom: 1px solid var(--color-border); }
.row-name { flex: 1 1 12em; font-weight: 500; }
.row-meta { color: var(--color-text-muted); }
.row-actions { display: flex; gap: var(--space-1); }
.running .row-name { color: var(--color-primary); }
</style>
