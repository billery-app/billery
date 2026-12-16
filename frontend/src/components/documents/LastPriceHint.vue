<template>
  <div v-if="last" class="last-price" data-testid="last-price">
    {{ $t('items.lastPrice', { price: formatCurrency(last.unitPrice), number: last.documentNumber, date: formatDate(last.documentDate) }) }}
    <button
      v-if="Number(last.unitPrice) !== Number(item.unitPrice)"
      type="button"
      class="btn btn-small btn-secondary"
      data-testid="last-price-use"
      @click="setItemField(item, 'unitPrice', Number(last.unitPrice))"
    >{{ $t('items.lastPriceUse') }}</button>
  </div>
</template>

<script setup lang="ts">
/**
 * Below a line of a catalog item: what this customer was charged for it last time, and a button
 * to take that price over (the Stammkunde who pays 65 € instead of 75 €). The document form
 * provides the prices (`useLastPrices`).
 */
import { computed, inject } from 'vue'
import { LAST_PRICES } from '../../composables/useLastPrices.ts'
import { setItemField } from '../../utils/documents/itemTree.ts'
import type { TreeItem } from '../../utils/documents/itemTree.ts'
import { formatCurrency, formatDate } from '../../utils/format.ts'

const props = defineProps<{
  /** The line. */
  item: TreeItem
}>()

const prices = inject(LAST_PRICES, null)

const last = computed(() => prices?.value.get(`${String(props.item.itemType ?? '').toLowerCase()}:${String(props.item.itemId ?? '')}`))
</script>

<style scoped>
.last-price { display: flex; align-items: center; gap: var(--space-2); margin: 2px 0 6px; color: var(--color-text-muted); font-size: var(--font-size-sm); }
</style>
