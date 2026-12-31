<template>
  <button type="button" class="btn btn-small btn-secondary" data-testid="package-open" @click="open = 'package'">{{ $t('catalog.packages.insert') }}</button>
  <button type="button" class="btn btn-small btn-secondary" :disabled="!customerId" data-testid="earlier-open" @click="open = 'earlier'">{{ $t('items.earlier.open') }}</button>
  <button v-if="invoice" type="button" class="btn btn-small btn-secondary" :disabled="!customerId" data-testid="unbilled-open" @click="open = 'unbilled'">{{ $t('unbilled.takeOpen') }}</button>
  <PackagePickerModal v-if="open === 'package'" @close="open = null" @take="add(packageLines($event.lines, resolvePrice ?? undefined))" />
  <EarlierItemsModal v-if="open === 'earlier'" :customer-id="Number(customerId)" @close="open = null" @take="add($event.map(lineFromEarlier))" />
  <UnbilledItemsModal v-if="open === 'unbilled'" :customer-id="Number(customerId)" :taken="taken" @close="open = null" @take="add($event.map(lineFromUnbilled))" />
</template>

<script setup lang="ts">
/**
 * Where the document form takes several lines at once from (out of `DocumentModal`, #84): a
 * service package (#143), the customer's earlier documents, and, for invoices, their unbilled
 * work. Each source opens its dialog and hands the form ordinary lines.
 */
import { inject, ref } from 'vue'
import EarlierItemsModal from './EarlierItemsModal.vue'
import PackagePickerModal from './PackagePickerModal.vue'
import UnbilledItemsModal from './UnbilledItemsModal.vue'
import { CATALOG_PRICE } from '../../utils/documents/customerPresets.ts'
import { lineFromEarlier, lineFromUnbilled } from '../../utils/documents/formItems.ts'
import { packageLines } from '../../utils/documents/packageLines.ts'
import type { TreeItem } from '../../utils/documents/itemTree.ts'

defineProps<{
  /** The document's customer; earlier lines and unbilled work need one. */
  customerId: number | string | null | undefined
  /** Whether the document is an invoice (only invoices bill unbilled work). */
  invoice: boolean
  /** Unbilled rows the form's lines bill already. */
  taken: number[]
}>()

const emit = defineEmits<{ add: [lines: TreeItem[]] }>()

const resolvePrice = inject(CATALOG_PRICE, null)
const open = ref<'package' | 'earlier' | 'unbilled' | null>(null)

function add(lines: TreeItem[]) {
  emit('add', lines)
  open.value = null
}
</script>
