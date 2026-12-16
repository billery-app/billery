<template>
  <div class="modal-backdrop" @click.self="emit('close')" @keydown.esc="emit('close')">
    <div ref="dialog" class="modal-panel usage-modal" role="dialog" aria-modal="true" aria-labelledby="usage-title" tabindex="-1">
      <h2 id="usage-title">{{ $t('catalog.usageTitle', { name: equipment.name }) }}</h2>
      <div v-if="loading" class="loading">{{ $t('common.loading') }}</div>
      <div v-else-if="error" class="error" role="alert">{{ error }}</div>
      <template v-else-if="items.length">
        <p class="usage-summary" data-testid="usage-summary">
          <strong>{{ usageCountLabel(items.length) }}</strong> · <strong>{{ formatAmount(total) }}</strong>
          {{ $t('catalog.usageSummary') }}
        </p>
        <div class="table-scroll" role="region" :aria-label="$t('catalog.usageTable')" tabindex="0">
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('dashboard.invoice') }}</th>
                <th>{{ $t('documents.columns.date') }}</th>
                <th>{{ $t('catalog.columns.service') }}</th>
                <th>{{ $t('catalog.columns.quantity') }}</th>
                <th>{{ $t('catalog.columns.unitPrice') }}</th>
                <th>{{ $t('catalog.columns.total') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(u, i) in items" :key="i">
                <td>{{ u.invoiceNumber }}</td>
                <td>{{ formatDate(u.invoiceDate) }}</td>
                <td>{{ u.serviceName }}</td>
                <td>{{ formatQuantity(u.quantity, u.unit) }}</td>
                <td>{{ formatCurrency(u.unitPrice) }}</td>
                <td>{{ formatCurrency(u.totalPrice) }}</td>
              </tr>
            </tbody>
            <tfoot>
              <tr class="usage-total">
                <th scope="row" colspan="5">{{ $t('catalog.usageSum', { count: usageCountLabel(items.length) }) }}</th>
                <td>{{ formatAmount(total) }}</td>
              </tr>
            </tfoot>
          </table>
        </div>
      </template>
      <div v-else class="empty-state">
        {{ $t('catalog.noUsage') }}
      </div>
      <div class="form-actions">
        <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.close') }}</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * The lines an equipment was used on (which invoices, which service, how much), with their sum:
 * opened from the amortisation cell of the catalog's equipment tab. Out of ArticlesServicesView
 * (#84), which gives the focus back to the cell on `close`.
 */
import { computed, nextTick, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import equipmentAPI from '../../services/api/equipmentService.js'
import { formatCurrency, formatDate, formatNumber } from '../../utils/format.ts'

/** One line of `GET /api/equipment/{id}/usage`. */
interface UsageLine {
  invoiceNumber?: string
  invoiceDate?: string
  serviceName?: string
  quantity?: number | string
  unit?: string
  unitPrice?: number | string
  totalPrice?: number | string
}

const props = defineProps<{
  /** The equipment whose usage is shown. */
  equipment: { id: number, name: string }
}>()

const emit = defineEmits<{ close: [] }>()

const { t } = useI18n()
const dialog = ref<HTMLElement | null>(null)
const items = ref<UsageLine[]>([])
const loading = ref(true)
const error = ref('')

/** Net revenue of the lines; cent amounts from the server, only displayed. */
const total = computed(() => items.value.reduce((sum, usage) => sum + (Number(usage.totalPrice) || 0), 0))

/** "1 Einsatz" / "n Einsätze". */
function usageCountLabel(count: number): string {
  return t('catalog.usageCount', Number(count) || 0)
}

/** A quantity with its unit in German notation ("1,5 Std"), without trailing zeros. */
function formatQuantity(quantity: number | string | undefined, unit?: string): string {
  const text = formatNumber(Number(quantity) || 0, { maximumFractionDigits: 3 })
  return unit ? `${text} ${unit}` : text
}

/** An amount that is always written out; `formatCurrency` shows "-" for zero. */
function formatAmount(amount: number | string): string {
  return formatCurrency(Number(amount) || 0)
}

onMounted(async () => {
  await nextTick()
  dialog.value?.focus()
  try {
    items.value = (await equipmentAPI.getUsage(props.equipment.id)).data
  } catch (err) {
    error.value = t('catalog.usageFailed', { reason: err instanceof Error ? err.message : String(err) })
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
/* A table of six columns: wide on a desktop, the table scrolls inside it. */
.modal-panel.usage-modal { display: flex; flex-direction: column; box-sizing: border-box; width: min(1000px, 95vw); min-width: 0; max-width: min(1000px, 95vw); max-height: 90dvh; overflow: hidden; }
.usage-modal:focus { outline: none; }
.usage-modal .table-scroll { flex: 1 1 auto; min-height: 0; overflow: auto; }
/* Numbers, dates and amounts stay on one line; only the service name (third column) wraps. */
.usage-modal tr > :not(:nth-child(3)) { white-space: nowrap; }
.usage-modal .form-actions { flex: 0 0 auto; justify-content: flex-end; }
.usage-modal .form-actions button { flex: 0 1 auto; }
.usage-summary { margin: 0 0 var(--space-3); color: var(--color-text-muted); font-size: var(--font-size-md); }
.usage-summary strong { color: var(--color-text-strong); }
.usage-total th, .usage-total td { font-weight: var(--font-weight-semibold); background: var(--color-surface-subtle); color: var(--color-text-strong); }

@media (max-width: 600px) {
  .modal-panel.usage-modal { width: 100%; max-width: none; }
  .usage-modal .form-actions button { flex: 1 1 auto; min-height: 42px; }
}
</style>
