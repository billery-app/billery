<template>
  <button
    v-if="tenantWritable() && open"
    type="button"
    class="btn btn-small btn-success quick-pay"
    :disabled="busy"
    :aria-label="$t('payments.markPaidLabel', { number: invoice.invoiceNumber })"
    data-testid="quick-pay"
    @click.stop="markPaid"
    @keydown.enter.stop
    @keydown.space.stop
  >{{ $t('payments.markPaid') }}</button>
</template>

<script setup>
import { tenantWritable } from '../../services/platform/session.js'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import invoiceAPI from '../../services/api/invoiceService.js'
import { showToast } from '../../composables/useToast.ts'
import { formatCurrency } from '../../utils/format.ts'
import { localToday } from '../../utils/dates.ts'
import { isOpenInvoice } from '../../utils/documents/documentStatus.ts'
import { isInvoice } from '../../data/documentTypes.ts'
import { notifyPaymentChanged } from '../../utils/documents/paymentEvents.ts'

/**
 * "Bezahlt" with one click (#72): records the whole open amount with today's date
 * (`POST /api/invoices/{id}/payments/full`) and offers "Rückgängig" in a toast, which reverses the
 * payment (payments are append-only, GoBD). Partial payments and other dates stay in the payment
 * form of the document view. Used in the document list and on the dashboard; the click never opens
 * the row it sits in. Shown only for an issued invoice that is not yet fully paid and not archived,
 * so a list can place it in every row.
 */
const props = defineProps({
  /** The open invoice (a row of the document list). */
  invoice: {
    type: /** @type {import('vue').PropType<import('@/api/types.js').InvoiceDto>} */ (Object),
    required: true
  }
})

/** `changed`: after the payment and after undoing it, the list reloads. */
const emit = defineEmits(['changed'])

const { t } = useI18n()
const busy = ref(false)

const open = computed(() =>
  !props.invoice.archived && isInvoice(props.invoice.documentTypeId) && isOpenInvoice(props.invoice.documentStatusId)
)

async function markPaid() {
  if (busy.value) return
  busy.value = true
  try {
    const payment = (await invoiceAPI.recordFullPayment(props.invoice.id, localToday())).data
    emit('changed')
    notifyPaymentChanged()
    showToast(
      t('payments.paidToast', { number: props.invoice.invoiceNumber, amount: formatCurrency(payment.amount) }),
      { kind: 'success', action: { label: t('payments.undo'), run: () => undo(payment.id) } }
    )
  } catch (err) {
    showToast(t('payments.paidFailed', { reason: /** @type {Error} */ (err).message }), { kind: 'error' })
  } finally {
    busy.value = false
  }
}

/** @param {number} paymentId */
async function undo(paymentId) {
  try {
    await invoiceAPI.reversePayment(props.invoice.id, paymentId)
    emit('changed') // lost if the button is gone by now; paymentEvents.ts tells the others
    notifyPaymentChanged()
    showToast(t('payments.undone', { number: props.invoice.invoiceNumber }))
  } catch (err) {
    showToast(t('payments.undoFailed', { reason: /** @type {Error} */ (err).message }), { kind: 'error' })
  }
}
</script>
