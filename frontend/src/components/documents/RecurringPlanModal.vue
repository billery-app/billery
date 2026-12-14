<template>
  <div v-if="visible" class="modal-backdrop recurring-backdrop" @click.self="close">
    <div class="modal-panel recurring-plan" role="dialog" aria-labelledby="recurring-title" data-testid="recurring-plan">
      <h2 id="recurring-title">{{ $t('recurring.setUpTitle') }}</h2>
      <p class="muted">{{ $t('recurring.setUpHint') }}</p>
      <p v-if="loadError" class="notice notice-error" role="alert">{{ loadError }}</p>
      <div v-else-if="needsPicker && loaded && !hasAnyInvoice" class="recurring-no-invoices" data-testid="recurring-no-invoices">
        <p class="muted">{{ $t('recurring.noInvoices') }}</p>
        <div class="modal-actions">
          <router-link to="/invoices?create=true" class="btn btn-primary" data-testid="recurring-create-invoice" @click="close">
            {{ $t('recurring.createInvoice') }}
          </router-link>
          <button type="button" class="btn btn-secondary" @click="close">{{ $t('common.cancel') }}</button>
        </div>
      </div>
      <form v-else class="recurring-form" @submit.prevent="save">
        <div v-if="needsPicker" class="form-group">
          <label for="recurring-source">{{ $t('recurring.source') }}</label>
          <input
            v-model="searchQuery"
            type="search"
            class="form-control recurring-search"
            :placeholder="$t('recurring.searchPlaceholder')"
            :aria-label="$t('recurring.searchPlaceholder')"
            data-testid="recurring-source-search"
          />
          <select
            id="recurring-source"
            v-model.number="selectedInvoiceId"
            class="form-control"
            :disabled="loadingInvoices || !invoices.length"
            required
            data-testid="recurring-source"
            @change="onSourceChange"
          >
            <option v-if="loadingInvoices" :value="null">{{ $t('documents.loading') }}</option>
            <option v-else-if="!invoices.length" :value="null">{{ $t('recurring.noMatches') }}</option>
            <option v-for="inv in invoices" :key="inv.id" :value="inv.id">{{ invoiceOptionLabel(inv) }}</option>
          </select>
        </div>
        <div class="form-group">
          <label for="recurring-interval">{{ $t('recurring.interval') }}</label>
          <select id="recurring-interval" v-model.number="intervalMonths" class="form-control" data-testid="recurring-interval">
            <option v-for="months in INTERVALS" :key="months" :value="months">{{ $t(`recurring.intervals.${months}`) }}</option>
          </select>
        </div>
        <div class="form-group">
          <label for="recurring-start">{{ $t('recurring.start') }}</label>
          <input
            id="recurring-start"
            v-model="startDate"
            type="date"
            class="form-control"
            required
            data-testid="recurring-start"
            @input="startDateEdited = true"
          />
        </div>
        <div class="form-group">
          <label for="recurring-end">{{ $t('recurring.endOptional') }}</label>
          <input id="recurring-end" v-model="endDate" type="date" class="form-control" :min="startDate" data-testid="recurring-end" />
        </div>
        <div class="form-group">
          <label class="inline-check" for="recurring-period">
            <input id="recurring-period" v-model="includeServicePeriod" type="checkbox" data-testid="recurring-period" />
            <span>{{ $t('recurring.includeServicePeriod') }}</span>
          </label>
          <p class="field-hint muted">{{ $t('recurring.includeServicePeriodHint') }}</p>
        </div>
        <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
        <div class="modal-actions">
          <button type="submit" class="btn btn-primary" :disabled="saving || !effectiveInvoiceId || !startDate" data-testid="recurring-save">{{ $t('recurring.setUp') }}</button>
          <button type="button" class="btn btn-secondary" @click="close">{{ $t('common.cancel') }}</button>
        </div>
      </form>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import recurringPlans, { INTERVALS } from '../../services/api/recurringPlanService.ts'
import invoiceService from '../../services/api/invoiceService.js'
import { FINAL_INVOICE, INVOICE, PARTED_INVOICE } from '../../data/documentTypes.ts'
import { isCancelled } from '../../utils/documents/documentStatus.ts'
import { showToast } from '../../composables/useToast.ts'
import { localToday } from '../../utils/dates.ts'
import { formatCurrency, formatDate } from '../../utils/format.ts'
import type { InvoiceDto } from '../../api/types.js'

const INVOICE_TYPES = [INVOICE, PARTED_INVOICE, FINAL_INVOICE]

/**
 * "Als Serie einrichten" (#71): repeats an invoice every month, quarter or year, from a first date
 * (preset: one month after the invoice, or today) to an optional end. Opened either from a document
 * view (fixed `invoiceId`) or from Settings → Wiederkehrende Rechnungen (`invoiceId` omitted, shows
 * a picker of existing non-cancelled invoices).
 */
const props = withDefaults(
  defineProps<{
    visible: boolean
    /** The invoice to repeat; omit or pass null to let the user pick one. */
    invoiceId?: number | null
    /** Its date (ISO), for the preset of the first date. */
    invoiceDate?: string | null
    api?: typeof recurringPlans
    invoicesApi?: typeof invoiceService
  }>(),
  { invoiceId: null, invoiceDate: null, api: () => recurringPlans, invoicesApi: () => invoiceService }
)
const emit = defineEmits<{ 'update:visible': [value: boolean]; created: [] }>()

const { t } = useI18n()
const intervalMonths = ref<number>(1)
const startDate = ref('')
const startDateEdited = ref(false)
const endDate = ref('')
const includeServicePeriod = ref(true)
const saving = ref(false)
const error = ref('')

const invoices = ref<InvoiceDto[]>([])
const selectedInvoiceId = ref<number | null>(null)
const searchQuery = ref('')
const loadingInvoices = ref(false)
const loaded = ref(false)
const hasAnyInvoice = ref(false)
const loadError = ref('')
let loadSeq = 0
let searchTimer: ReturnType<typeof setTimeout> | null = null

const needsPicker = computed(() => props.invoiceId === null)
const effectiveInvoiceId = computed(() => (needsPicker.value ? selectedInvoiceId.value : props.invoiceId))

/** One interval after the invoice, or today when it has no date or that day has passed. */
function presetStart(sourceDate: string | null | undefined): string {
  const today = localToday()
  if (!sourceDate) return today
  const date = new Date(`${sourceDate}T00:00:00`)
  const day = date.getDate()
  date.setMonth(date.getMonth() + intervalMonths.value, 1)
  const lastDay = new Date(date.getFullYear(), date.getMonth() + 1, 0).getDate()
  date.setDate(Math.min(day, lastDay))
  const next = localToday(date)
  return next < today ? today : next
}

function invoiceOptionLabel(inv: InvoiceDto): string {
  const number = inv.invoiceNumber || t('recurring.draftSource', { date: formatDate(inv.invoiceDate) })
  const customer = inv.customerName || '-'
  return `${number} · ${customer} · ${formatCurrency(inv.grossAmount)}`
}

async function loadInvoices(query: string): Promise<void> {
  const seq = ++loadSeq
  loadingInvoices.value = true
  loadError.value = ''
  try {
    const response = await props.invoicesApi.getInvoicePage({
      page: 0,
      size: 50,
      types: INVOICE_TYPES,
      archived: false,
      q: query.trim() || undefined
    })
    if (seq !== loadSeq) return
    const eligible = (response.data?.items ?? []).filter(inv => inv.id != null && !inv.billingKind && !isCancelled(inv.documentStatusId))
    invoices.value = eligible
    if (!query.trim()) {
      hasAnyInvoice.value = eligible.length > 0
    }
    if (!eligible.some(inv => inv.id === selectedInvoiceId.value)) {
      selectedInvoiceId.value = eligible[0]?.id ?? null
      if (!startDateEdited.value) {
        startDate.value = presetStart(eligible[0]?.invoiceDate)
      }
    }
  } catch (err) {
    if (seq !== loadSeq) return
    loadError.value = t('common.loadFailed', { reason: (err as Error).message })
  } finally {
    if (seq === loadSeq) {
      loadingInvoices.value = false
      loaded.value = true
    }
  }
}

function onSourceChange(): void {
  if (startDateEdited.value) return
  const chosen = invoices.value.find(inv => inv.id === selectedInvoiceId.value)
  startDate.value = presetStart(chosen?.invoiceDate)
}

watch(searchQuery, query => {
  if (!props.visible || !needsPicker.value || !loaded.value) return
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    void loadInvoices(query)
  }, 200)
})

watch(
  () => props.visible,
  open => {
    if (!open) {
      if (searchTimer) clearTimeout(searchTimer)
      return
    }
    intervalMonths.value = 1
    startDateEdited.value = false
    startDate.value = presetStart(props.invoiceDate)
    endDate.value = ''
    includeServicePeriod.value = true
    error.value = ''
    loadError.value = ''
    if (needsPicker.value) {
      selectedInvoiceId.value = null
      searchQuery.value = ''
      invoices.value = []
      loaded.value = false
      hasAnyInvoice.value = false
      void loadInvoices('')
    }
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})

function close(): void {
  emit('update:visible', false)
}

async function save(): Promise<void> {
  if (effectiveInvoiceId.value === null || !startDate.value) return
  saving.value = true
  error.value = ''
  try {
    const plan = await props.api.create({
      sourceInvoiceId: effectiveInvoiceId.value,
      intervalMonths: intervalMonths.value,
      startDate: startDate.value,
      endDate: endDate.value || undefined,
      includeServicePeriod: includeServicePeriod.value
    })
    showToast(t('recurring.created', { date: formatDate(plan.nextDate) }), { kind: 'success' })
    emit('created')
    close()
  } catch (err) {
    error.value = (err as Error).message
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.recurring-plan {
  max-width: 480px;
}

.recurring-plan h2 {
  margin: 0 0 var(--space-2);
}

.recurring-plan > .muted {
  margin: 0 0 var(--space-4);
}

.recurring-search {
  margin-bottom: var(--space-2);
}

.recurring-form .inline-check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-weight: 500;
  cursor: pointer;
}

.recurring-form .inline-check input[type='checkbox'] {
  width: auto;
  margin: 0;
  flex-shrink: 0;
}

.field-hint {
  margin: var(--space-1) 0 0;
  font-size: 0.875rem;
}

.recurring-form .modal-actions,
.recurring-no-invoices .modal-actions {
  display: flex;
  gap: var(--space-2);
  justify-content: flex-end;
  margin-top: var(--space-3);
}
</style>
