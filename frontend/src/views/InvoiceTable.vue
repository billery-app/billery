<template>
  <div class="table-scroll" role="region" :aria-label="$t('documents.tableLabel')" tabindex="0">
    <table class="data-table">
      <thead>
        <tr>
          <th>{{ isInvoiceTab ? $t('documents.columns.invoiceNumber') : $t('documents.columns.number') }}</th>
          <th>{{ $t('dashboard.columns.customer') }}</th>
          <th>{{ $t('documents.columns.date') }}</th>
          <th v-if="documentType !== COST_CALCULATION">{{ isInvoiceTab ? $t('dashboard.columns.due') : $t('documents.columns.validUntil') }}</th>
          <th>{{ $t('documents.columns.net') }}</th>
          <th>{{ $t('documents.columns.gross') }}</th>
          <th>{{ $t('documents.columns.status') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="invoice in invoices"
          :key="invoice.id"
          :class="[{ archived: invoice.archived, 'overdue-row': isInvoiceTab && !invoice.cancelsInvoiceId && isInvoiceOverdue(invoice) }, 'clickable-row']"
          :data-tour="guidedRowTourAttr(invoice)"
          tabindex="0"
          :aria-label="$t('documents.open', { number: invoice.invoiceNumber || $t('documents.draft') })"
          @click="emit('open', invoice)"
          @keydown.enter.prevent="emit('open', invoice)"
          @keydown.space.prevent="emit('open', invoice)"
        >
          <td>{{ invoice.invoiceNumber }}<small v-if="invoice.billingKind && !invoice.cancelsInvoiceId" class="stage-type">{{ $t(`billing.${invoice.billingKind}`) }}</small></td>
          <td>{{ invoice.customerName }}</td>
          <td>{{ formatDate(invoice.invoiceDate) }}</td>
          <td v-if="documentType !== COST_CALCULATION">{{ formatDate(invoice.dueDate || invoice.offerValidUntil) }}</td>
          <td>{{ formatCurrency(invoice.netAmount) }}</td>
          <td>{{ formatCurrency(invoice.grossAmount) }}</td>
          <td><DocumentStatusCell :invoice="invoice" /></td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<script setup lang="ts">
import type { InvoiceDto } from '@/api/types.js'
import { COST_CALCULATION } from '../data/documentTypes.ts'
import { formatCurrency, formatDate } from '../utils/format.ts'
import { isInvoiceOverdue } from '../utils/documents/documentStatus.ts'
import { guidedTourState } from '../utils/tour/guidedTour.ts'
import DocumentStatusCell from '../components/documents/DocumentStatusCell.vue'

defineProps<{ invoices: InvoiceDto[], documentType: number, isInvoiceTab: boolean }>()
const emit = defineEmits<{ open: [invoice: InvoiceDto] }>()

/** Mark only the documents created by the active tour. */
function guidedRowTourAttr(invoice: InvoiceDto) {
  if (!guidedTourState.active || !invoice) return undefined
  if (guidedTourState.createdOffer?.id && invoice.id === guidedTourState.createdOffer.id) {
    return 'guided-offer-row'
  }
  if (guidedTourState.convertedInvoice?.id && invoice.id === guidedTourState.convertedInvoice.id) {
    return 'guided-invoice-row'
  }
  return undefined
}
</script>

<style scoped>
.stage-type { display: block; color: var(--color-text-muted); }
.data-table tr.archived { background: var(--color-surface-muted); opacity: 0.8; }
.data-table tr.overdue-row td { color: var(--color-danger); }
</style>
