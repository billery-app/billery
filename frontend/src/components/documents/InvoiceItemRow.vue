<template>
  <div class="invoice-item-row" :class="{ 'is-child': depth > 0, 'is-note': isNote }" :style="indentStyle">
    <div class="row-fields">
      <input
        :value="item.itemName"
        :placeholder="isNote ? $t('items.noteTitle') : $t('items.name')"
        class="row-input"
        data-testid="item-name"
        @input="setItemField(item, 'itemName', inputValue($event))"
      />
      <textarea
        ref="description"
        :value="item.itemDescription"
        :placeholder="isNote ? $t('items.noteText') : $t('items.description')"
        class="row-textarea"
        :rows="isNote ? 2 : 1"
        @input="setItemField(item, 'itemDescription', inputValue($event))"
      />
      <template v-if="!isNote">
        <AmountInput
          :model-value="item.quantity"
          :scale="4"
          :placeholder="$t('items.quantity')"
          data-testid="item-quantity"
          @update:model-value="setItemField(item, 'quantity', $event)"
        />
        <input
          :value="item.unit"
          :placeholder="$t('items.unit')"
          class="row-input row-input-unit"
          @input="setItemField(item, 'unit', inputValue($event))"
        />
        <AmountInput
          :model-value="item.unitPrice"
          :scale="2"
          :placeholder="$t('items.price')"
          data-testid="item-price"
          @update:model-value="setItemField(item, 'unitPrice', $event)"
        />
        <select
          v-if="showTaxRate"
          :value="item.taxRate"
          class="row-input row-input-rate"
          :title="$t('items.vatRate')"
          data-testid="item-tax-rate"
          @change="setItemField(item, 'taxRate', numberOrText(inputValue($event)))"
        >
          <option v-for="rate in VAT_RATES" :key="rate" :value="rate">{{ rate }} %</option>
        </select>
        <span class="row-total">{{ formatCurrency(lineTotalOf(item)) }}</span>
      </template>
      <button
        type="button"
        class="btn btn-small btn-danger"
        :title="removeTitle"
        @click="onRemoveClick"
      >×</button>
    </div>

    <LastPriceHint v-if="!isNote" :item="item" />

    <div class="row-actions">
      <SnippetPicker :location="isNote ? 'freeText' : 'lineDescription'" :field="description" />
      <button
        v-if="canHaveChildren && !showChildPicker"
        type="button"
        class="btn btn-small btn-secondary"
        @click="showChildPicker = true"
      >{{ $t('items.addSub') }}</button>
      <span v-else-if="!canHaveChildren" class="row-hint">{{ $t('items.maxDepth') }}</span>
    </div>

    <InvoiceItemSuggestions
      :row-suggestions="rowSuggestions" :can-have-children="canHaveChildren"
      @add="addSuggestedLine" @add-sub="addSuggestedSubItem"
      @dismiss-suggestion="emit('dismiss-suggestion', $event)"
    />

    <InvoiceItemPicker
      :open="showChildPicker" :item="item" :articles="articles" :services="services"
      :all-items="effectiveAllItems" :dismissed-suggestions="dismissedSuggestions"
      @add="addChild" @close="showChildPicker = false"
    />

    <div v-if="item.children && item.children.length" class="children">
      <InvoiceItemRow
        v-for="(child, cIdx) in item.children"
        :key="child._key"
        :item="child"
        :parent-array="item.children"
        :index="Number(cIdx)"
        :articles="articles"
        :services="services"
        :all-items="effectiveAllItems"
        :dismissed-suggestions="dismissedSuggestions"
        :depth="depth + 1"
        :max-depth="maxDepth"
        :show-tax-rate="showTaxRate"
        @dismiss-suggestion="emit('dismiss-suggestion', $event)"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import InvoiceItemSuggestions from './InvoiceItemSuggestions.vue'
import type { TreeItem } from '../../utils/documents/itemTree.ts'
import type { CatalogArticle, CatalogService, ItemSuggestion } from '../../utils/documents/itemSuggestions.ts'
import InvoiceItemPicker from './InvoiceItemPicker.vue'
import SnippetPicker from '../snippets/SnippetPicker.vue'
import AmountInput from './AmountInput.vue'
import LastPriceHint from './LastPriceHint.vue'
import { COMPANIONS } from '../../composables/useCompanions.ts'
import { CATALOG_PRICE } from '../../utils/documents/customerPresets.ts'
import { formatCurrency } from '../../utils/format.ts'
import { inputValue } from '../../utils/dom.ts'
import { addChildItem, insertItemAfter, lineTotalOf, numberOrText, removeItemAt, setItemField } from '../../utils/documents/itemTree.ts'
import { useI18n } from 'vue-i18n'
import { ref, computed, inject } from 'vue'
import { VAT_RATES } from '../../utils/documents/vat.ts'
import { buildLineItemFromSuggestion, suggestionsForItem } from '../../utils/documents/itemSuggestions.ts'

const { t } = useI18n()
const description = ref<HTMLTextAreaElement | null>(null)

/** Editable fields also accept intermediate text values from the amount inputs. */
interface Row extends TreeItem {
  itemType?: string | null
  itemId?: number | null
  itemDescription?: string
  quantity?: number | string | null
  unitPrice?: number | string | null
  children?: Row[]
}

const props = withDefaults(defineProps<{
  item: Row
  parentArray: Row[]
  index: number
  articles?: CatalogArticle[]
  services?: CatalogService[]
  allItems?: Row[] | null
  dismissedSuggestions?: string[]
  depth?: number
  maxDepth?: number
  showTaxRate?: boolean
}>(), {
  articles: () => [], services: () => [], allItems: null, dismissedSuggestions: () => [],
  depth: 0, maxDepth: 2, showTaxRate: true
})
const emit = defineEmits<{ 'dismiss-suggestion': [key: string] }>()

const effectiveAllItems = computed(() => (Array.isArray(props.allItems) ? props.allItems : props.parentArray))

const companions = inject(COMPANIONS, null)
const resolvePrice = inject(CATALOG_PRICE, null)
const rowSuggestions = computed(() =>
  suggestionsForItem(
    props.item, props.articles, props.services, effectiveAllItems.value,
    props.dismissedSuggestions, companions?.value, resolvePrice ?? undefined
  )
)

const canHaveChildren = computed(() => props.depth + 1 < props.maxDepth)

const isNote = computed(() => (props.item.itemType || '').toLowerCase() === 'custom')

const indentStyle = computed(() => ({
  marginLeft: `${props.depth * 24}px`
}))

const removeTitle = computed(() => {
  const hasChildren = props.item.children && props.item.children.length > 0
  return hasChildren ? t('items.removeWithSubs') : t('items.remove')
})

const showChildPicker = ref(false)
function addChild(child: TreeItem) {
  addChildItem(props.item, child, generateKey())
}

function addSuggestedLine(suggestion: ItemSuggestion) {
  const line = buildLineItemFromSuggestion(suggestion, generateKey(), props.item.parentItemId || null)
  insertItemAfter(props.parentArray, props.index, line)
}

function addSuggestedSubItem(suggestion: ItemSuggestion) {
  if (!canHaveChildren.value) return
  addChild(buildLineItemFromSuggestion(suggestion, generateKey(), props.item.id || null))
}

function onRemoveClick() {
  removeItemAt(props.parentArray, props.index)
}


let _keyCounter = 0
function generateKey() {
  _keyCounter += 1
  return `item-${Date.now()}-${_keyCounter}`
}
</script>

<style scoped>
.invoice-item-row {
  box-sizing: border-box;
  width: auto;
  max-width: 100%;
  min-width: 0;
  margin-bottom: 6px;
  background: white;
  border: 1px solid var(--color-border-strong);
  border-radius: 4px;
  padding: 6px 8px;
}

.invoice-item-row.is-child {
  background: var(--color-surface-subtle);
  border-left: 3px solid var(--color-border-strong);
}

.row-fields {
  display: flex;
  width: 100%;
  max-width: 100%;
  min-width: 0;
  gap: 6px;
  align-items: center;
  flex-wrap: nowrap;
}

.row-input {
  flex: 1;
  min-width: 0;
  max-width: 100%;
  box-sizing: border-box;
  padding: 5px 6px;
  border: 1px solid var(--color-border-strong);
  border-radius: 4px;
  font-size: 13px;
}

.row-input-num {
  flex: 0 0 70px;
  text-align: right;
}

.row-input-rate {
  flex: 0 0 72px;
}

.row-input-unit {
  flex: 0 0 70px;
}

.row-textarea {
  flex: 2;
  min-width: 0;
  max-width: 100%;
  box-sizing: border-box;
  padding: 5px 6px;
  border: 1px solid var(--color-border-strong);
  border-radius: 4px;
  font-size: 13px;
  font-family: inherit;
  resize: vertical;
  min-height: 32px;
}

.row-total {
  flex: 0 0 90px;
  min-width: 0;
  text-align: right;
  font-variant-numeric: tabular-nums;
  font-size: 13px;
  color: var(--color-text-strong);
}

.invoice-item-row.is-note {
  background: var(--color-warning-soft);
  border-left: 3px solid var(--color-warning);
}

.row-actions {
  flex-wrap: wrap;
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 4px;
}

.row-hint {
  font-size: 11px;
  color: var(--color-text-subtle);
  font-style: italic;
}

.children {
  max-width: 100%;
  min-width: 0;
  margin-top: 6px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

@media (max-width: 800px) {
  .row-fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); align-items: center; }
  .row-input,
  .row-textarea { font-size: 16px; }
  .row-fields > .row-input:first-child,
  .row-textarea { grid-column: 1 / -1; width: 100%; }
  .row-input-num, .row-input-unit, .row-input-rate { grid-column: auto; width: 100%; flex: auto; }
  .row-total { grid-column: 1; flex: auto; text-align: left; overflow-wrap: anywhere; }
  .row-fields > .btn-danger { grid-column: 2; justify-self: end; min-width: 0; min-height: 36px; }
  .row-fields > * { min-width: 0; }
}
</style>
