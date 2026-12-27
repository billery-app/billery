<template>
  <section v-if="error || (summary && (summary.total || !summary.closed))" class="billing">
    <h3>{{ $t('billing.title') }}</h3>
    <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
    <template v-if="summary">
      <dl>
        <div><dt>{{ $t('billing.agreed') }}</dt><dd>{{ formatCurrency(summary.agreedNet) }}</dd></div>
        <div><dt>{{ $t('billing.paid') }}</dt><dd>{{ formatCurrency(summary.paidGross) }}</dd></div>
        <div><dt>{{ $t('billing.remaining') }}</dt><dd>{{ formatCurrency(summary.remainingNet) }}</dd></div>
      </dl>
      <button
        v-for="stage in summary.stages" :key="stage.id" type="button" class="stage"
        @click="stage.id && emit('open', stage.id)">
        <span>{{ $t(`billing.${stage.kind}`) }} {{ stage.number }}</span>
        <span>{{ statusText(INVOICE, stage.status) }}</span>
        <span>{{ formatCurrency(stage.paid) }} / {{ formatCurrency(stage.gross) }}</span>
      </button>
      <div v-if="(summary.total ?? 0) > 20" class="actions">
        <button type="button" class="btn btn-secondary" :disabled="page === 0" @click="load(page - 1)">{{ $t('billing.newer') }}</button>
        <button type="button" class="btn btn-secondary" :disabled="(page + 1) * 20 >= (summary.total ?? 0)" @click="load(page + 1)">{{ $t('billing.older') }}</button>
      </div>
      <p v-if="summary.refundDue">{{ $t('errors.billing.refund') }}</p>
      <p v-else-if="summary.draft">{{ $t('errors.billing.draft') }}</p>
      <template v-else-if="!summary.closed && canWrite">
        <button v-if="!editing" type="button" class="btn btn-secondary" @click="editing = true">
          {{ $t('billing.start') }}
        </button>
        <form v-else @submit.prevent="create">
          <label>{{ $t('billing.method') }}
            <select v-model="mode" data-testid="billing-mode">
              <option v-for="option in modes" :key="option" :value="option">{{ $t(`billing.${option}`) }}</option>
            </select>
          </label>
          <p v-if="blocked" role="status">{{ $t('errors.billing.open') }}</p>
          <template v-else>
            <label v-if="advance">{{ $t(mode === 'percent' ? 'billing.share' : 'billing.net') }}
              <input
                v-model.number="value" type="number" step="0.01" min="0.01" required
                :max="mode === 'percent' ? 100 : summary.remainingNet" data-testid="billing-amount" />
            </label>
            <fieldset v-else>
              <legend>{{ $t(mode === 'PARTIAL' ? 'billing.completed' : 'billing.scope') }}</legend>
              <label v-for="pos in summary.available" :key="pos" class="choice">
                <input v-model="selected" type="checkbox" :value="pos" />
                {{ pos }}. {{ offer.items?.[pos - 1]?.itemName }}
              </label>
            </fieldset>
            <template v-if="mode === 'FINAL'">
              <div v-for="(extra, index) in extras" :key="index" class="extra">
                <label>{{ $t('billing.extra') }}<input v-model.trim="extra.name" maxlength="255" required /></label>
                <label>{{ $t('billing.net') }}<input v-model.number="extra.net" type="number" min="0.01" step="0.01" required /></label>
                <label v-if="offer.taxTreatment === 'STANDARD'">{{ $t('catalog.columns.vat') }}
                  <select v-model.number="extra.rate"><option v-for="rate in [19, 7]" :key="rate" :value="rate">{{ formatRate(rate) }}</option></select>
                </label>
                <button type="button" class="btn btn-secondary" @click="extras.splice(index, 1)">{{ $t('billing.remove') }}</button>
              </div>
              <button type="button" class="btn btn-secondary" @click="extras.push({ name: '', rate: offer.taxRate ?? 19 })">{{ $t('billing.add') }}</button>
            </template>
            <div class="dates">
              <label>{{ $t('view.date') }}<input v-model="date" type="date" required /></label>
              <label>{{ $t('view.due') }}<input v-model="due" type="date" :min="date" /></label>
              <label>{{ $t('billing.from') }}<input v-model="start" type="date" required /></label>
              <label>{{ $t('billing.until') }}<input v-model="end" type="date" :min="start" /></label>
            </div>
            <p>{{ $t('billing.hint') }}</p>
          </template>
          <div class="actions">
            <button type="submit" class="btn btn-primary" :disabled="busy || blocked || (!advance && !selected.length && !(mode === 'FINAL' && extras.length))">
              {{ $t('billing.create') }}
            </button>
            <button type="button" class="btn btn-secondary" :disabled="busy" @click="editing = false">{{ $t('common.cancel') }}</button>
          </div>
        </form>
      </template>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { components } from '../../api/schema.d.ts'
import type { InvoiceDto } from '../../api/types.js'
import { apiClient } from '../../services/platform/baseService.js'
import { tenantWritable } from '../../services/platform/session.js'
import { canWrite as mayWrite } from '../../utils/roles.ts'
import { formatCurrency } from '../../utils/format.ts'
import { formatRate } from '../../utils/documents/vat.ts'
import { localToday } from '../../utils/dates.ts'
import { useDocumentType } from '../../composables/useDocumentType.js'
import { INVOICE } from '../../data/documentTypes.ts'

type Schemas = components['schemas']
const props = defineProps<{ offer: InvoiceDto }>()
const emit = defineEmits<{ open: [id: number], active: [active: boolean] }>()
const { t } = useI18n()
const { statusText } = useDocumentType()
/** The parent keys the component by offer so requests cannot change another job. */
const url = `/invoices/${props.offer.id}/billing`
const summary = ref<Schemas['Summary']>()
const page = ref(0)
const editing = ref(false)
const busy = ref(false)
const error = ref('')
const modes = ['percent', 'fixed', 'PARTIAL', 'FINAL'] as const
const mode = ref<typeof modes[number]>('percent')
const value = ref<number>()
const date = ref(localToday())
const due = ref('')
const start = ref(props.offer.workStartDate || localToday())
const end = ref(props.offer.workEndDate || '')
const selected = ref<number[]>([])
const extras = ref<Schemas['Extra'][]>([])
const advance = computed(() => mode.value === 'percent' || mode.value === 'fixed')
const blocked = computed(() => mode.value === 'FINAL' && summary.value?.openAdvances)
const canWrite = computed(() => tenantWritable() && !props.offer.archived && mayWrite())

watch(mode, () => {
  value.value = undefined
  selected.value = mode.value === 'FINAL' ? [...(summary.value?.available ?? [])] : []
})

/** Amounts and stage availability always come from the server. */
async function load(index: number) {
  try {
    const { data } = await apiClient.get<Schemas['Summary']>(url, { params: { page: index } })
    summary.value = data
    page.value = index
    emit('active', !!data.total)
  } catch (err) {
    error.value = t('common.loadFailed', { reason: (err as Error).message })
  }
}
onMounted(() => load(0))

/** Reuse the key after a lost response. getRandomValues also works on self-hosted HTTP. */
let requestId: string | undefined
function newId() {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = ((bytes[6] ?? 0) & 15) | 64
  bytes[8] = ((bytes[8] ?? 0) & 63) | 128
  return Array.from(bytes, (n, i) => ([4, 6, 8, 10].includes(i) ? '-' : '') + n.toString(16).padStart(2, '0')).join('')
}

async function create() {
  if (busy.value || blocked.value) return
  busy.value = true
  error.value = ''
  requestId ??= newId()
  const request: Schemas['BillingRequest'] = {
    requestId, revision: summary.value?.revision,
    invoiceDate: date.value, dueDate: due.value || undefined,
    workStartDate: start.value, workEndDate: end.value || undefined,
    kind: mode.value === 'PARTIAL' || mode.value === 'FINAL' ? mode.value : 'ADVANCE',
    amount: mode.value === 'fixed' ? value.value : undefined,
    percent: mode.value === 'percent' ? value.value : undefined,
    positions: advance.value ? undefined : selected.value,
    extras: mode.value === 'FINAL' ? extras.value : undefined
  }
  try {
    const { data } = await apiClient.post<InvoiceDto>(url, request)
    if (data.id) emit('open', data.id)
  } catch (err) {
    error.value = (err as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.billing {
  padding: var(--space-4);
  margin: var(--space-4) 0;
  background: var(--color-surface-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}
h3, dd { margin: 0; }
dl, .actions, .extra, .dates, .stage { display: flex; gap: var(--space-3); flex-wrap: wrap; }
dl, .stage { justify-content: space-between; }
dt, p { color: var(--color-text-muted); }
dd { font-weight: var(--font-weight-semibold); font-variant-numeric: tabular-nums; }
.stage {
  text-align: left;
  cursor: pointer;
  color: var(--color-primary);
  padding: var(--space-3) 0;
  background: transparent;
  border: 0;
  border-top: 1px solid var(--color-border);
  width: 100%;
}
.stage:hover { text-decoration: underline; }
form { display: grid; gap: var(--space-3); }
label { display: grid; gap: var(--space-1); min-width: 0; }
.extra { align-items: end; }
.extra label, .dates label { flex: 1 1 9rem; }
input, select, fieldset { min-width: 0; max-width: 100%; }
fieldset { border: 1px solid var(--color-border); }
.choice { display: flex; align-items: center; padding: var(--space-1); overflow-wrap: anywhere; }
.choice input { width: auto; }
</style>
