<template>
  <span :class="['status', statusClass(invoice.documentStatusId)]">{{ statusText(invoice.documentTypeId, invoice.documentStatusId) }}</span>
  <DunningBadge :dunning="invoice.dunning" />
  <QuickPayButton :invoice="invoice" />
</template>

<script setup>
import { useDocumentType } from '../../composables/useDocumentType.js'
import DunningBadge from './DunningBadge.vue'
import QuickPayButton from './QuickPayButton.vue'

/**
 * The status column of a document list row: the status pill, the dunning stage the invoice has
 * reached (#70) and the one-click "Bezahlt" of an open invoice (#72).
 */
defineProps({
  /** The listed document (`InvoiceDto`). */
  invoice: {
    type: /** @type {import('vue').PropType<import('@/api/types.js').InvoiceDto>} */ (Object),
    required: true
  }
})

const { statusClass, statusText } = useDocumentType()
</script>
