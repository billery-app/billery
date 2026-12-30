<template>
  <div v-if="billingAddress || cashDiscount" class="customer-presets-info">
    <div v-if="billingAddress" class="preset-info-line" data-testid="customer-billing-address">
      <strong>{{ $t('docForm.billingAddress') }}</strong> {{ billingAddress }}
    </div>
    <div v-if="cashDiscount" class="preset-info-line" data-testid="cash-discount-info">
      <strong>{{ $t('docForm.cashDiscount') }}</strong>
      {{ $t('docForm.cashDiscountValue', { percent: formatSkontoPercent(cashDiscount.percent), days: cashDiscount.days }) }}
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import {
  effectiveCashDiscount,
  formatBillingAddress,
  formatSkontoPercent,
  type CustomerPresetLike,
  type OwnerPresetLike
} from '../../utils/documents/customerPresets.ts'

const props = defineProps<{
  customer: CustomerPresetLike | null
  owner: OwnerPresetLike | null
  isInvoice: boolean
}>()

const billingAddress = computed(() => formatBillingAddress(props.customer))
const cashDiscount = computed(() =>
  props.isInvoice && props.customer ? effectiveCashDiscount(props.customer, props.owner) : null
)
</script>

<style scoped>
.customer-presets-info {
  background: var(--color-surface-subtle);
  border: 1px solid var(--color-border);
  border-radius: 6px;
  padding: 8px 12px;
  font-size: 0.9em;
  color: var(--color-text-strong);
  display: flex;
  flex-direction: column;
  gap: 4px;
}
</style>
