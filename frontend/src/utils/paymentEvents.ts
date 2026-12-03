import { ref } from 'vue'

/**
 * Counts the payments recorded or undone with "Bezahlt" (#72). A view whose row disappears after
 * the payment (the dashboard's overdue card) loses its `QuickPayButton`, and Vue drops events of an
 * unmounted component, so "Rückgängig" in the toast could not tell it. Such a view watches this
 * counter instead of the button's `changed` event.
 */
export const paymentChanges = ref(0)

/** Called by `QuickPayButton` after a payment and after undoing it. */
export function notifyPaymentChanged(): void {
  paymentChanges.value++
}
