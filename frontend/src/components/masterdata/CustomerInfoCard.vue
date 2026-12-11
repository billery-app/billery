<template>
  <div class="card info-card" data-testid="customer-info">
    <h2>{{ customerDisplayName(customer) }}</h2>
    <p v-if="contact" class="contact-person">{{ $t('customerDetail.contact', { name: contact }) }}</p>
    <div class="info-grid">
      <div class="info-item">
        <label>{{ $t('customerDetail.address') }}</label>
        <span>{{ customer.street }} {{ customer.houseNumber }}, {{ customer.postalCode }} {{ customer.city }}</span>
      </div>
      <div class="info-item">
        <label>{{ $t('customerDetail.phone') }}</label>
        <span>{{ customer.phone || '-' }}</span>
      </div>
      <div class="info-item">
        <label>{{ $t('customerDetail.email') }}</label>
        <span>{{ customer.email || '-' }}</span>
      </div>
      <div class="info-item">
        <label>{{ $t('customerDetail.taxId') }}</label>
        <span>{{ customer.taxId || '-' }}</span>
      </div>
      <div v-if="customer.buyerReference" class="info-item">
        <label>{{ $t('customerDetail.buyerReference') }}</label>
        <span>{{ customer.buyerReference }}</span>
      </div>
      <div v-if="customer.note" class="info-item full-width">
        <label>{{ $t('customerDetail.note') }}</label>
        <span>{{ customer.note }}</span>
      </div>
    </div>
    <slot />
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { Customer } from '../../api/types.js'
import { customerContactName, customerDisplayName } from '../../utils/customerName.ts'

/**
 * The master data of a customer on its detail page: the name (company or person, #119), the
 * contact person of a company, address, contact details and references. The default slot takes
 * the page's actions.
 */
const props = defineProps<{ customer: Customer }>()

const contact = computed(() => customerContactName(props.customer))
</script>

<style scoped>
.info-card h2 { margin: 0 0 4px; color: var(--color-text); }
.contact-person { margin: 0; color: var(--color-text-muted); }
.info-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
  gap: 15px;
  margin: 16px 0 20px;
}
.info-item { display: flex; flex-direction: column; gap: 5px; }
.info-item.full-width { grid-column: 1 / -1; }
.info-item label { font-weight: bold; color: var(--color-text-muted); font-size: 0.9em; }
.info-item span { color: var(--color-text); }

@media (max-width: 600px) {
  .info-grid { grid-template-columns: minmax(0, 1fr); }
}
</style>
