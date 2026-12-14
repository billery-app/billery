<template>
  <section v-if="total > 0" class="card overdue-card" data-testid="overdue-invoices" :aria-labelledby="headingId">
    <header class="overdue-header">
      <h2 :id="headingId">{{ $t('payments.overdueTitle', { count: total }) }}</h2>
      <span class="overdue-links">
        <router-link :to="dunningLink" data-testid="dunning-due-link">{{ $t('dunning.dueLink') }}</router-link>
        <router-link v-if="total > items.length" :to="allLink">{{ $t('dashboard.showAll') }}</router-link>
      </span>
    </header>
    <div class="table-scroll table-scroll--compact" role="region" :aria-label="$t('payments.overdueTitle', { count: total })" tabindex="0">
      <table class="data-table">
        <thead>
          <tr>
            <th>{{ $t('dashboard.columns.number') }}</th>
            <th>{{ $t('dashboard.columns.customer') }}</th>
            <th>{{ $t('dashboard.columns.due') }}</th>
            <th class="numeric">{{ $t('payments.open') }}</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="invoice in items"
            :key="invoice.id"
            class="clickable-row"
            tabindex="0"
            :aria-label="$t('dashboard.openInvoice', { number: invoice.invoiceNumber })"
            @click="emit('open', invoice.id)"
            @keydown.enter.prevent="emit('open', invoice.id)"
          >
            <td>{{ invoice.invoiceNumber }} <DunningBadge :dunning="invoice.dunning" /></td>
            <td>{{ invoice.customerName }}</td>
            <td class="overdue">{{ formatDate(invoice.dueDate) }}</td>
            <td class="numeric">{{ formatCurrency(openAmount(invoice)) }}</td>
            <td class="numeric"><QuickPayButton :invoice="invoice" /></td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<script setup>
import { onMounted, ref, watch } from 'vue'
import invoiceAPI from '../../services/api/invoiceService.js'
import QuickPayButton from './QuickPayButton.vue'
import DunningBadge from './DunningBadge.vue'
import { formatCurrency, formatDate } from '../../utils/format.ts'
import { FINAL_INVOICE, INVOICE, PARTED_INVOICE } from '../../data/documentTypes.ts'
import { paymentChanges } from '../../utils/documents/paymentEvents.ts'

/**
 * The overdue invoices on the dashboard (#72): due date passed, not (fully) paid, whatever period
 * the dashboard shows. The first five in the order of the document list, each with "Bezahlt"; all
 * of them are the document list's "Überfällig" filter (linked), and the dunning stage each has
 * reached with a link to the invoices due for their next stage (#70). Hidden while nothing is
 * overdue. Loads through the paged list
 * (`GET /api/invoices/page`, status `overdue`), so it costs one query.
 */
/**
 * `open(id)`: a row was chosen, open the document. `changed`: a payment was recorded or undone, the
 * dashboard reloads its figures and this card ({@link load}).
 */
const emit = defineEmits(['open', 'changed'])

const SIZE = 5
const headingId = 'overdue-invoices-title'
const allLink = { path: '/invoices', query: { type: 'invoice', year: 'all', filter: 'overdue' } }
/** The invoices whose next dunning stage is due (#70). */
const dunningLink = { path: '/invoices', query: { type: 'invoice', year: 'all', filter: 'dunningDue' } }

/** @type {import('vue').Ref<import('@/api/types.js').InvoiceDto[]>} */
const items = ref([])
const total = ref(0)

/**
 * Gross minus paid, never below 0.
 * @param {import('@/api/types.js').InvoiceDto} invoice
 */
function openAmount(invoice) {
  return Math.max(0, Math.round(((invoice.grossAmount || 0) - (invoice.paidAmount || 0)) * 100) / 100)
}

async function load() {
  try {
    const page = (await invoiceAPI.getInvoicePage({
      page: 0,
      size: SIZE,
      types: [INVOICE, PARTED_INVOICE, FINAL_INVOICE],
      archived: false,
      status: 'overdue'
    })).data
    items.value = page.items
    total.value = page.total
  } catch {
    // a hint, not the dashboard's main content: without it the rest still works
    items.value = []
    total.value = 0
  }
}

onMounted(load)

// Its row is gone after "Bezahlt", so the button's own event would not arrive after "Rückgängig".
watch(paymentChanges, () => emit('changed'))

/** Reloads the card (the dashboard calls it with its other figures). */
defineExpose({ load })
</script>

<style scoped>
.overdue-card { margin-bottom: var(--space-6); border-color: var(--color-danger-border); }
.overdue-header { display: flex; justify-content: space-between; align-items: baseline; gap: var(--space-3); margin-bottom: var(--space-3); }
.overdue-header h2 { margin: 0; font-size: 1.1rem; color: var(--color-danger); }
.overdue-links { display: flex; gap: var(--space-3); flex-wrap: wrap; }
.overdue { color: var(--color-danger); }
/* On a phone the card fits the screen: number, open amount and "Bezahlt" (the heading says overdue). */
@media (max-width: 760px) {
  .overdue-card .data-table { min-width: 0; }
  .overdue-card th:nth-child(2),
  .overdue-card td:nth-child(2),
  .overdue-card th:nth-child(3),
  .overdue-card td:nth-child(3) { display: none; }
  .overdue-card td:first-child { white-space: nowrap; }
}
</style>
