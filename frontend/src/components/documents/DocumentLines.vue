<template>
  <div class="items-section">
    <h3>{{ $t('view.items') }}</h3>
    <div v-if="flatItems.length" class="table-scroll" role="region" :aria-label="$t('view.items')" tabindex="0">
    <table class="items-table">
      <thead>
        <tr>
          <th>{{ $t('view.position') }}</th>
          <th>{{ $t('view.articleService') }}</th>
          <th class="numeric">{{ $t('catalog.columns.quantity') }}</th>
          <th class="numeric">{{ $t('catalog.columns.unit') }}</th>
          <th class="numeric">{{ $t('view.unitPrice') }}</th>
          <th v-if="mixedRates" class="numeric">{{ $t('catalog.columns.vat') }}</th>
          <th class="numeric">{{ $t('catalog.columns.total') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="(entry, index) in flatItems"
          :key="entry.item.id || index"
          :class="{ 'item-row-child': entry.depth > 0 }"
        >
          <td>{{ index + 1 }}</td>
          <td :class="{ 'item-description-cell': entry.depth > 0 }">
            <div class="item-name">{{ entry.item.itemName || $t('view.noName') }}</div>
            <div v-if="entry.item.itemDescription" class="item-description">{{ entry.item.itemDescription }}</div>
          </td>
          <td class="numeric">{{ formatNumber(entry.item.quantity ?? 0, { maximumFractionDigits: 4 }) }}</td>
          <td class="numeric">{{ entry.item.unit || '-' }}</td>
          <td class="numeric">{{ formatCurrency(entry.item.unitPrice) }}</td>
          <td v-if="mixedRates" class="numeric">{{ entry.item.itemType?.toLowerCase() === 'custom' ? '' : formatRate(entry.item.taxRate ?? 0) }}</td>
          <td class="numeric">{{ formatCurrency(entry.item.totalPrice) }}</td>
        </tr>
      </tbody>
    </table>
    </div>
    <div v-else class="no-items">{{ $t('view.noItems') }}</div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { InvoiceItemDto } from '../../api/types.js'
import { formatNumber, formatCurrency } from '../../utils/format.ts'
import { formatRate } from '../../utils/documents/vat.ts'

const props = defineProps<{ items?: InvoiceItemDto[], mixedRates: boolean }>()

/** Keep descendants immediately below their parent, in the order shown on the PDF. */
function flatten(items: InvoiceItemDto[] = [], depth = 0): { item: InvoiceItemDto, depth: number }[] {
  return items.flatMap(item => [{ item, depth }, ...flatten(item.children ?? [], depth + 1)])
}

const flatItems = computed(() => flatten(props.items ?? []))
</script>

<style scoped>
.items-section {
  margin-bottom: 24px;
}

.items-section h3 {
  margin: 0 0 12px 0;
  color: var(--color-text-strong);
  font-size: 1.1em;
}

.items-table {
  width: 100%;
  border-collapse: collapse;
}

.items-table th,
.items-table td {
  padding: 12px;
  text-align: left;
  border-bottom: 1px solid var(--color-border);
}

.items-table th {
  background: var(--color-surface-subtle);
  font-weight: 600;
  color: var(--color-text-strong);
  font-size: 0.85em;
}

.items-table td {
  color: var(--color-text-strong);
}

.items-table .numeric {
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.item-name {
  font-weight: 500;
}

.item-description {
  font-size: 0.85em;
  color: var(--color-text-muted);
  margin-top: 2px;
}

.item-row-child td {
  background: var(--color-surface-subtle);
}

.item-description-cell {
  padding-left: 32px;
}

.item-description-cell .item-name {
  font-size: 12px;
  color: var(--color-text-muted);
  font-weight: 400;
}

.no-items {
  padding: 20px;
  text-align: center;
  color: var(--color-text-muted);
  font-style: italic;
  background: var(--color-surface-subtle);
  border-radius: 8px;
}

</style>
