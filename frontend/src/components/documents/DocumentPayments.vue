<template>
  <div v-if="payments.length" class="payments-section" data-testid="document-payments">
    <h3>{{ $t('view.payments') }}</h3>
    <div class="table-scroll" role="region" :aria-label="$t('view.payments')" tabindex="0">
      <table class="payments-table">
        <thead>
          <tr>
            <th>{{ $t('documents.columns.date') }}</th>
            <th class="numeric">{{ $t('dashboard.columns.amount') }}</th>
            <th>{{ $t('view.method') }}</th>
            <th>{{ $t('view.referenceNote') }}</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="p in payments" :key="p.id" :class="{ reversed: isReversed(p) || p.reversesPaymentId }">
            <td>{{ formatDate(p.paymentDate) }}</td>
            <td class="numeric">{{ formatCurrency(p.amount) }}</td>
            <td>{{ p.paymentMethod || '-' }}</td>
            <td>{{ [p.reference, p.notes].filter(Boolean).join(' – ') || '-' }}</td>
            <td>
              <button
                v-if="tenantWritable() && !p.reversesPaymentId && !isReversed(p)"
                class="btn btn-small btn-secondary"
                :disabled="busy"
                @click="emit('reverse', p)"
              >{{ $t('view.reverse') }}</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>

<script setup>
import { tenantWritable } from '../../services/platform/session.js'
import { formatCurrency, formatDate } from '../../utils/format.ts'

/**
 * The payments of an issued invoice in the document view: date, amount, method, reference, and
 * "Stornieren" for a payment that is neither a reversal nor reversed. Reversals and reversed
 * payments are struck through; nothing is ever removed (GoBD). Asking and reversing is the parent's
 * job (`DocumentViewModal`): this part only shows and emits.
 */
const props = defineProps({
  /** All payments of the invoice, reversals included, oldest first. */
  payments: {
    type: /** @type {import('vue').PropType<import('@/api/types.js').Payment[]>} */ (Array),
    required: true
  },
  /** An action is running: the buttons wait. */
  busy: { type: Boolean, default: false }
})

/** `reverse`: the user wants to reverse this payment (the parent asks and acts). */
const emit = defineEmits(['reverse'])

/** @param {import('@/api/types.js').Payment} payment */
function isReversed(payment) {
  return props.payments.some(p => p.reversesPaymentId === payment.id)
}
</script>

<style scoped>
.payments-section { margin-bottom: 24px; }
.payments-section h3 { margin: 0 0 12px 0; color: var(--color-text-strong); font-size: 1.1em; }
.payments-table { width: 100%; border-collapse: collapse; }
.payments-table th,
.payments-table td { padding: 12px; text-align: left; border-bottom: 1px solid var(--color-border); color: var(--color-text-strong); }
.payments-table th { background: var(--color-surface-subtle); font-weight: 600; font-size: 0.85em; }
.payments-table .numeric { text-align: right; font-variant-numeric: tabular-nums; }
.payments-table tr.reversed td { color: var(--color-text-subtle); text-decoration: line-through; }
</style>
