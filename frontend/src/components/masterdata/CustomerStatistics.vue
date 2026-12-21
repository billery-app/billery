<script setup lang="ts">
import { computed } from 'vue'
import type { CustomerSummaryDto } from '@/api/types.js'
import { formatCurrency } from '@/utils/format.ts'

/** Server totals include all pages and partial payments. */
const props = defineProps<{ summary: CustomerSummaryDto | null }>()
const totalRevenue = computed(() => Number(props.summary?.received ?? 0))
const openAmount = computed(() => Number(props.summary?.open ?? 0))
</script>

<template>
  <div class="stats-grid">
    <div class="card stat-card">
      <h3>{{ $t('customerDetail.revenue') }}</h3>
      <p class="stat-value">{{ formatCurrency(totalRevenue) }}</p>
    </div>
    <div class="card stat-card">
      <h3>{{ $t('customerDetail.open') }}</h3>
      <p class="stat-value" :class="{ 'negative': openAmount > 0 }">{{ formatCurrency(openAmount) }}</p>
    </div>
    <div class="card stat-card">
      <h3>{{ $t('customerDetail.invoiceCount') }}</h3>
      <p class="stat-value">{{ summary?.invoices ?? 0 }}</p>
    </div>
    <div class="card stat-card">
      <h3>{{ $t('customerDetail.offerCount') }}</h3>
      <p class="stat-value">{{ summary?.offers ?? 0 }}</p>
    </div>
    <div class="card stat-card">
      <h3>{{ $t('customerDetail.calculationCount') }}</h3>
      <p class="stat-value">{{ summary?.calculations ?? 0 }}</p>
    </div>
  </div>
</template>

<style scoped>
.stats-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 15px;
}

.stat-card {
  padding: 15px;
  text-align: center;
}

.stat-card h3 {
  margin: 0 0 10px 0;
  font-size: 0.9em;
  color: var(--color-text-muted);
}

.stat-value {
  margin: 0;
  font-size: 1.5em;
  font-weight: bold;
  color: var(--color-text);
}

.stat-value.negative {
  color: var(--color-danger);
}
</style>
