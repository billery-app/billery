<template>
  <div class="comparison" data-testid="post-calculation">
    <p v-if="loading" role="status">{{ $t('common.loading') }}</p>
    <p v-else-if="error" role="alert" class="notice notice-error">{{ error }}</p>
    <p v-else-if="!report">{{ $t('postCalc.noInvoice') }}</p>
    <template v-else>
      <p v-if="!embedded" class="caption">
        <strong>{{ $t(report.settled ? 'postCalc.settled' : 'postCalc.interim') }}</strong>
        {{ $t('postCalc.asOf', { date: formatDate(report.lastInvoiceDate), count: report.invoiceCount }) }}
      </p>
      <dl v-if="!embedded" class="totals">
        <div><dt>{{ $t('postCalc.planned') }}</dt><dd>{{ formatCurrency(report.planned) }}</dd></div>
        <div><dt>{{ $t('postCalc.invoiced') }}</dt><dd>{{ formatCurrency(report.invoiced) }}</dd></div>
        <div><dt>{{ $t('postCalc.delta') }}</dt><dd>{{ signed(report.difference) }}</dd></div>
        <div><dt>{{ $t('postCalc.margin') }}</dt><dd>{{ formatCurrency(report.articleMargin) }}</dd></div>
      </dl>
      <p v-if="!report.settled">{{ $t('postCalc.progress') }}</p>
      <div class="lines">
        <div class="columns" aria-hidden="true">
          <span>{{ $t('postCalc.line') }}</span>
          <span>{{ $t('postCalc.planned') }}</span>
          <span>{{ $t('postCalc.invoiced') }}</span>
          <span>{{ $t('postCalc.delta') }}</span>
        </div>
        <div v-for="(row, index) in report.lines" :key="index" class="line">
          <div class="description">
            <strong>{{ row.position }} {{ row.name }}</strong>
            <small v-if="row.advance">{{ $t('billing.ADVANCE') }}</small>
            <small v-else-if="!row.position">{{ $t('postCalc.extra') }}</small>
            <small v-else-if="!row.invoiceNumber">{{ $t(report.settled ? 'postCalc.dropped' : 'postCalc.pending') }}</small>
            <small v-if="row.invoiceNumber">{{ row.invoiceNumber }}</small>
          </div>
          <div>
            <span class="label">{{ $t('postCalc.planned') }}</span>
            {{ formatCurrency(row.planned) }}
            <small v-if="row.plannedQuantity != null">{{ quantity(row.plannedQuantity) }} {{ row.unit }}</small>
          </div>
          <div>
            <span class="label">{{ $t('postCalc.invoiced') }}</span>
            {{ formatCurrency(row.invoiced) }}
            <small v-if="row.invoicedQuantity != null">{{ quantity(row.invoicedQuantity) }} {{ row.unit }}</small>
          </div>
          <div>
            <span class="label">{{ $t('postCalc.delta') }}</span>
            <strong>{{ signed(row.difference) }}</strong>
          </div>
          <small v-if="row.missingCost" class="basis">{{ $t('postCalc.unknown') }}</small>
          <small v-else-if="row.purchase != null" class="basis">
            {{ $t('postCalc.costLine', { cost: formatCurrency(row.purchase), margin: formatCurrency(row.articleMargin) }) }}
          </small>
        </div>
      </div>
      <p v-if="report.missingCosts" class="notice notice-warning">{{ $t('postCalc.incomplete', { count: report.missingCosts }) }}</p>
      <p class="note">{{ $t('postCalc.note') }}</p>
    </template>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { components } from '../../api/schema.d.ts'
import { apiClient } from '../../services/platform/baseService.js'
import { formatCurrency, formatDate, formatNumber } from '../../utils/format.ts'

const props = defineProps<{ planId: number, embedded?: boolean }>()
const { t } = useI18n()
type Report = components['schemas']['PostCalculation']
const report = ref<Report>()
const loading = ref(false)
const error = ref('')
const quantity = (n: number) => formatNumber(n, { maximumFractionDigits: 4 })
const signed = (n?: number) => (n != null && n > 0 ? '+' : '') + formatCurrency(n)

/** Only load an expanded comparison. Switching documents must discard the previous response. */
watch(() => props.planId, async (id, _, invalidate) => {
  const request = new AbortController()
  invalidate(() => request.abort())
  loading.value = true
  error.value = ''
  try {
    const response = await apiClient.get<Report>(`/invoices/${id}/post-calculation`, { signal: request.signal })
    if (!request.signal.aborted) report.value = response.status === 204 ? undefined : response.data
  } catch (err) {
    if (!request.signal.aborted) error.value = t('common.loadFailed', { reason: (err as Error).message })
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}, { immediate: true })
</script>

<style scoped>
.comparison { container-type: inline-size; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.comparison > p, .totals { margin: var(--space-3) 0; }
.caption, .totals { display: flex; flex-wrap: wrap; gap: var(--space-3); justify-content: space-between; }
.totals { background: var(--color-surface-subtle); padding: var(--space-3); border-radius: var(--radius-md); }
dd { margin: var(--space-1) 0 0; font-weight: 600; }
dt, small, .columns, .note, .label { font-size: .86rem; color: var(--color-text-strong); }
.columns, .line {
  display: grid;
  grid-template-columns: minmax(0, 1.65fr) repeat(3, minmax(0, 1fr));
  align-items: baseline;
  text-align: right;
  gap: var(--space-2);
  padding: var(--space-3) 0;
}
.columns span:first-child, .description, .basis { text-align: left; }
.line { border-top: 1px solid var(--color-border); }
small { display: block; margin-top: var(--space-1); }
.basis { grid-column: 1 / -1; }
.label { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
@container (max-width: 36rem) {
  .columns { display: none; }
  .caption { gap: var(--space-1); }
  .line { grid-template-columns: repeat(3, minmax(0, 1fr)); text-align: left; }
  .description { grid-column: 1 / -1; }
  .label { display: block; position: static; width: auto; height: auto; clip-path: none; margin-bottom: var(--space-1); }
  .totals { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
