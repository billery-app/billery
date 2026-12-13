<template>
  <div v-if="documents.length" class="table-scroll" role="region" :aria-label="tableLabel" tabindex="0">
    <table class="data-table">
      <thead>
        <tr>
          <th>{{ numberLabel }}</th>
          <th>{{ $t('documents.columns.date') }}</th>
          <th v-if="deadlineLabel">{{ deadlineLabel }}</th>
          <th>{{ $t('documents.columns.net') }}</th>
          <th>{{ $t('documents.columns.gross') }}</th>
          <th>{{ $t('documents.columns.status') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="document in documents"
          :key="document.id"
          class="clickable-row"
          tabindex="0"
          :aria-label="$t('documents.open', { number: document.invoiceNumber || rowName })"
          @click="emit('open', document)"
          @keydown.enter.prevent="emit('open', document)"
          @keydown.space.prevent="emit('open', document)"
        >
          <td>{{ document.invoiceNumber }}</td>
          <td>{{ formatDate(document.invoiceDate) }}</td>
          <td v-if="deadlineLabel">{{ formatDate(document.dueDate || document.offerValidUntil) }}</td>
          <td>{{ formatCurrency(document.netAmount) }}</td>
          <td>{{ formatCurrency(document.grossAmount) }}</td>
          <td>
            <span :class="['status', dt.statusClass(document.documentStatusId)]">
              {{ dt.statusText(document.documentTypeId, document.documentStatusId) }}
            </span>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
  <div v-else class="empty-state">{{ emptyText }}</div>
</template>

<script setup lang="ts">
/**
 * The table of one tab of the customer card: invoices with their due date, offers with their
 * validity, cost calculations without a deadline (Prüfbericht F5 / F7). A row opens the document.
 */
import type { InvoiceDto } from '@/api/types.js'
import { useDocumentType } from '../../composables/useDocumentType.js'
import { formatCurrency, formatDate } from '../../utils/format.ts'

defineProps<{
  /** The rows loaded so far. */
  documents: InvoiceDto[]
  /** Header of the number column. */
  numberLabel: string
  /** Header of the deadline column; empty for no deadline column. */
  deadlineLabel: string
  /** Accessible name of the scrolling table. */
  tableLabel: string
  /** Shown when the tab has no document. */
  emptyText: string
  /** A row's name while it has no number (a draft). */
  rowName: string
}>()

const emit = defineEmits<{ open: [document: InvoiceDto] }>()

const dt = useDocumentType()
</script>

<style scoped>
.empty-state {
  padding: 40px;
  text-align: center;
  color: var(--color-text-muted);
  font-style: italic;
}
</style>
