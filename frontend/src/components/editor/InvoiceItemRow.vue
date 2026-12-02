<template>
  <!-- eslint-disable vue/no-mutating-props -- the row edits its item in place: the line-item tree is one reactive structure owned by DocumentModal (sub-items, AGENTS.md); copying it per row is a refactor of its own -->
  <div class="invoice-item-row" :class="{ 'is-child': depth > 0, 'is-note': isNote }" :style="indentStyle">
    <div class="row-fields">
      <input
        v-model="item.itemName"
        :placeholder="isNote ? $t('items.noteTitle') : $t('items.name')"
        class="row-input"
        data-testid="item-name"
      />
      <textarea
        v-if="isNote"
        v-model="item.itemDescription"
        :placeholder="$t('items.noteText')"
        class="row-textarea"
        rows="2"
      />
      <input
        v-else
        v-model="item.itemDescription"
        :placeholder="$t('items.description')"
        class="row-input row-input-wide"
      />
      <template v-if="!isNote">
        <input
          v-model.number="item.quantity"
          type="number"
          min="0"
          step="1"
          :placeholder="$t('items.quantity')"
          class="row-input row-input-num"
        />
        <input
          v-model="item.unit"
          :placeholder="$t('items.unit')"
          class="row-input row-input-unit"
        />
        <input
          v-model.number="item.unitPrice"
          type="number"
          min="0"
          step="0.01"
          :placeholder="$t('items.price')"
          class="row-input row-input-num"
        />
        <select
          v-if="showTaxRate"
          v-model.number="item.taxRate"
          class="row-input row-input-rate"
          :title="$t('items.vatRate')"
          data-testid="item-tax-rate"
        >
          <option v-for="rate in VAT_RATES" :key="rate" :value="rate">{{ rate }} %</option>
        </select>
        <span class="row-total">{{ formatCurrency(item.quantity * item.unitPrice) }}</span>
      </template>
      <button
        type="button"
        class="btn btn-small btn-danger"
        :title="removeTitle"
        @click="onRemoveClick"
      >×</button>
    </div>

    <div class="row-actions">
      <button
        v-if="canHaveChildren && !showChildPicker"
        type="button"
        class="btn btn-small btn-secondary"
        @click="showChildPicker = true"
      >{{ $t('items.addSub') }}</button>
      <span v-else-if="!canHaveChildren" class="row-hint">{{ $t('items.maxDepth') }}</span>
    </div>

    <div
      v-if="rowSuggestions.length"
      class="item-suggestions"
      role="region"
      :aria-label="$t('items.suggestionRegion')"
      data-testid="item-suggestions"
      data-tour="item-suggestions"
    >
      <span class="suggestion-prefix">{{ $t('items.suggestionPrefix') }}</span>
      <div
        v-for="suggestion in rowSuggestions"
        :key="suggestion.key"
        class="suggestion-chip"
        data-testid="item-suggestion"
      >
        <span class="suggestion-label">
          <strong class="suggestion-name">{{ suggestion.name }}</strong>
          <span class="suggestion-price">{{ formatSuggestionPrice(suggestion) }}</span>
        </span>
        <div class="suggestion-actions">
          <button
            type="button"
            class="btn btn-small btn-primary"
            data-testid="suggestion-add"
            @click="addSuggestedLine(suggestion)"
          >{{ $t('items.add') }}</button>
          <button
            v-if="canHaveChildren"
            type="button"
            class="btn btn-small btn-secondary"
            data-testid="suggestion-add-sub"
            @click="addSuggestedSubItem(suggestion)"
          >{{ $t('items.addAsSub') }}</button>
          <button
            type="button"
            class="suggestion-dismiss"
            :title="$t('items.dismissSuggestion')"
            :aria-label="$t('items.dismissSuggestion')"
            data-testid="suggestion-dismiss"
            @click="emit('dismiss-suggestion', suggestion.key)"
          >×</button>
        </div>
      </div>
    </div>

    <div v-if="showChildPicker" class="child-picker">
      <div class="child-picker-tabs">
        <button
          type="button"
          :class="['tab', childTab === 'articles' ? 'active' : '']"
          @click="childTab = 'articles'"
        >{{ $t('catalog.articles') }}</button>
        <button
          type="button"
          :class="['tab', childTab === 'services' ? 'active' : '']"
          @click="childTab = 'services'"
        >{{ $t('catalog.services') }}</button>
        <button
          type="button"
          :class="['tab', childTab === 'custom' ? 'active' : '']"
          @click="childTab = 'custom'"
        >{{ $t('items.freeText') }}</button>
      </div>

      <div v-if="childTab === 'articles'" class="child-selector">
        <select v-model="childArticleId" @change="onChildArticleSelect">
          <option value="">{{ $t('items.chooseArticle') }}</option>
          <optgroup v-if="childArticleGroups.suggested.length" :label="$t('items.suggestedGroup')">
            <option v-for="a in childArticleGroups.suggested" :key="`s-${a.id}`" :value="a.id">
              {{ a.name }} ({{ formatCurrency(a.salesPrice) }})
            </option>
          </optgroup>
          <optgroup v-if="childArticleGroups.suggested.length && childArticleGroups.other.length" :label="$t('items.otherArticlesGroup')">
            <option v-for="a in childArticleGroups.other" :key="a.id" :value="a.id">
              {{ a.name }} ({{ formatCurrency(a.salesPrice) }})
            </option>
          </optgroup>
          <template v-else-if="!childArticleGroups.suggested.length">
            <option v-for="a in childArticleGroups.other" :key="a.id" :value="a.id">
              {{ a.name }} ({{ formatCurrency(a.salesPrice) }})
            </option>
          </template>
        </select>
        <div v-if="childArticle" class="child-preview">
          <span>{{ childArticle.name }} — {{ childArticle.description }}</span>
          <button type="button" class="btn btn-small btn-primary" @click="addChildFromArticle">{{ $t('items.add') }}</button>
        </div>
      </div>

      <div v-if="childTab === 'services'" class="child-selector">
        <select v-model="childServiceId" @change="onChildServiceSelect">
          <option value="">{{ $t('items.chooseService') }}</option>
          <optgroup v-if="childServiceGroups.suggested.length" :label="$t('items.suggestedGroup')">
            <option v-for="s in childServiceGroups.suggested" :key="`s-${s.id}`" :value="s.id">
              {{ s.name }} {{ $t('items.perHour', { rate: formatCurrency(s.hourlyRate) }) }}
            </option>
          </optgroup>
          <optgroup v-if="childServiceGroups.suggested.length && childServiceGroups.other.length" :label="$t('items.otherServicesGroup')">
            <option v-for="s in childServiceGroups.other" :key="s.id" :value="s.id">
              {{ s.name }} {{ $t('items.perHour', { rate: formatCurrency(s.hourlyRate) }) }}
            </option>
          </optgroup>
          <template v-else-if="!childServiceGroups.suggested.length">
            <option v-for="s in childServiceGroups.other" :key="s.id" :value="s.id">
              {{ s.name }} {{ $t('items.perHour', { rate: formatCurrency(s.hourlyRate) }) }}
            </option>
          </template>
        </select>
        <div v-if="childService" class="child-preview">
          <span>{{ childService.name }} — {{ childService.description }}</span>
          <button type="button" class="btn btn-small btn-primary" @click="addChildFromService">{{ $t('items.add') }}</button>
        </div>
      </div>

      <div v-if="childTab === 'custom'" class="child-selector">
        <button type="button" class="btn btn-small btn-primary" @click="addCustomChild">{{ $t('items.addFreeSub') }}</button>
      </div>

      <button type="button" class="btn btn-small btn-secondary child-picker-close" @click="closeChildPicker">{{ $t('common.close') }}</button>
    </div>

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

<script setup>
import { useI18n } from 'vue-i18n'
import { ref, computed } from 'vue'
import { VAT_RATES } from '../../utils/vat.ts'
import {
  buildLineItemFromSuggestion,
  linkedCatalogIds,
  partitionCatalogByIds,
  suggestionsForItem
} from '../../utils/itemSuggestions.ts'

const { t } = useI18n()

const props = defineProps({
  item: { type: Object, required: true },
  parentArray: { type: Array, required: true },
  index: { type: Number, required: true },
  articles: { type: /** @type {import('vue').PropType<import('@/types.js').CatalogArticle[]>} */ (Array), default: () => [] },
  services: { type: /** @type {import('vue').PropType<import('@/types.js').CatalogService[]>} */ (Array), default: () => [] },
  allItems: { type: Array, default: null },
  dismissedSuggestions: { type: /** @type {import('vue').PropType<string[]>} */ (Array), default: () => [] },
  depth: { type: Number, default: 0 },
  maxDepth: { type: Number, default: 2 },
  // Only regularly taxed documents have a VAT rate per line (see utils/vat.ts).
  showTaxRate: { type: Boolean, default: true }
})

const emit = defineEmits(['dismiss-suggestion'])

const effectiveAllItems = computed(() => (Array.isArray(props.allItems) ? props.allItems : props.parentArray))

const rowSuggestions = computed(() =>
  suggestionsForItem(props.item, props.articles, props.services, effectiveAllItems.value, props.dismissedSuggestions)
)

const childArticleGroups = computed(() =>
  partitionCatalogByIds(
    props.articles,
    linkedCatalogIds(effectiveAllItems.value, props.articles, props.services, 'article', props.dismissedSuggestions)
  )
)

const childServiceGroups = computed(() =>
  partitionCatalogByIds(
    props.services,
    linkedCatalogIds(effectiveAllItems.value, props.articles, props.services, 'service', props.dismissedSuggestions)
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
const childTab = ref('custom')
const childArticleId = ref(/** @type {number|''} */ (''))
const childArticle = ref(null)
const childServiceId = ref(/** @type {number|''} */ (''))
const childService = ref(null)

function onChildArticleSelect() {
  childArticle.value = props.articles.find(a => a.id === childArticleId.value) || null
}

function onChildServiceSelect() {
  childService.value = props.services.find(s => s.id === childServiceId.value) || null
}

function ensureChildrenArray() {
  if (!props.item.children) {
    // eslint-disable-next-line vue/no-mutating-props -- see the template: the tree is edited in place
    props.item.children = []
  }
}

function addChild(child) {
  ensureChildrenArray()
  child._key = generateKey()
  child.parentItemId = props.item.id || null
  // eslint-disable-next-line vue/no-mutating-props -- see the template: the tree is edited in place
  props.item.children.push(child)
}

function addChildFromArticle() {
  if (!childArticle.value) return
  addChild({
    itemType: 'article',
    itemId: childArticle.value.id,
    itemName: childArticle.value.name,
    itemDescription: childArticle.value.description,
    quantity: 1,
    unitPrice: childArticle.value.salesPrice,
    unit: childArticle.value.unit || 'Stk',
    taxRate: Number(childArticle.value.taxRate ?? 19),
    totalPrice: 0
  })
  childArticleId.value = ''
  childArticle.value = null
  showChildPicker.value = false
}

function addChildFromService() {
  if (!childService.value) return
  addChild({
    itemType: 'service',
    itemId: childService.value.id,
    itemName: childService.value.name,
    itemDescription: childService.value.description,
    quantity: 1,
    unitPrice: childService.value.hourlyRate,
    unit: childService.value.unit || 'Std',
    taxRate: Number(childService.value.taxRate ?? 19),
    totalPrice: 0
  })
  childServiceId.value = ''
  childService.value = null
  showChildPicker.value = false
}

function addCustomChild() {
  addChild({
    itemType: 'custom',
    itemId: 0,
    itemName: '',
    itemDescription: '',
    quantity: 1,
    unitPrice: 0,
    unit: '',
    taxRate: Number(props.item.taxRate ?? 19),
    totalPrice: 0
  })
  showChildPicker.value = false
}

function closeChildPicker() {
  showChildPicker.value = false
  childArticleId.value = ''
  childArticle.value = null
  childServiceId.value = ''
  childService.value = null
}

function addSuggestedLine(suggestion) {
  const line = buildLineItemFromSuggestion(suggestion, generateKey(), props.item.parentItemId || null)
  // eslint-disable-next-line vue/no-mutating-props -- see the template: the tree is edited in place
  props.parentArray.splice(props.index + 1, 0, line)
}

function addSuggestedSubItem(suggestion) {
  if (!canHaveChildren.value) return
  addChild(buildLineItemFromSuggestion(suggestion, generateKey(), props.item.id || null))
}

function formatSuggestionPrice(suggestion) {
  const formatted = formatCurrency(suggestion.unitPrice)
  return suggestion.itemType === 'service'
    ? t('items.perHour', { rate: formatted })
    : `(${formatted})`
}

function onRemoveClick() {
  // eslint-disable-next-line vue/no-mutating-props -- see the template: the tree is edited in place
  props.parentArray.splice(props.index, 1)
}

function formatCurrency(amount) {
  if (amount === null || amount === undefined || isNaN(amount)) return '-'
  return new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' }).format(amount)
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

.row-input-wide {
  flex: 2;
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

.item-suggestions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-2);
  padding: var(--space-2) var(--space-3);
  background: var(--color-primary-soft);
  border: 1px solid var(--color-primary-border);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-sm);
}

.suggestion-prefix {
  color: var(--color-text-muted);
  font-weight: var(--font-weight-medium);
}

.suggestion-chip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  flex: 1 1 220px;
  min-width: 0;
  padding: var(--space-1) var(--space-2);
  background: var(--color-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.suggestion-label {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1);
  min-width: 0;
  color: var(--color-text);
  overflow-wrap: anywhere;
}

.suggestion-name {
  font-weight: var(--font-weight-semibold);
}

.suggestion-price {
  color: var(--color-text-muted);
  font-variant-numeric: tabular-nums;
}

.suggestion-actions {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
}

.suggestion-dismiss {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  cursor: pointer;
  padding: 2px 6px;
  border-radius: var(--radius-sm);
  font-size: var(--font-size-md);
  line-height: 1;
}

.suggestion-dismiss:hover,
.suggestion-dismiss:focus-visible {
  background: var(--color-surface-muted);
  color: var(--color-text);
}

.child-picker {
  box-sizing: border-box;
  width: 100%;
  max-width: 100%;
  min-width: 0;
  margin-top: 6px;
  padding: 8px;
  background: var(--color-surface-muted);
  border: 1px dashed var(--color-border-strong);
  border-radius: 4px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.child-picker-tabs {
  display: flex;
  gap: 4px;
}

.child-picker-tabs .tab {
  padding: 4px 10px;
  border: none;
  background: var(--color-border);
  cursor: pointer;
  border-radius: 4px;
  font-size: 12px;
}

.child-picker-tabs .tab.active {
  background: var(--color-primary);
  color: white;
}

.child-selector {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.child-selector select {
  box-sizing: border-box;
  width: 100%;
  max-width: 100%;
  min-width: 0;
  padding: 5px;
  border: 1px solid var(--color-border-strong);
  border-radius: 4px;
  font-size: 13px;
}

.child-preview {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  background: white;
  padding: 6px 8px;
  border-radius: 4px;
  border: 1px solid var(--color-border-strong);
  font-size: 12px;
  min-width: 0;
  max-width: 100%;
}

.child-preview > span {
  min-width: 0;
  overflow-wrap: anywhere;
}

.child-picker-close {
  align-self: flex-end;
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
  .row-textarea,
  .child-selector select { font-size: 16px; }
  .row-fields > .row-input:first-child,
  .row-input-wide,
  .row-textarea { grid-column: 1 / -1; width: 100%; }
  .row-input-num, .row-input-unit, .row-input-rate { grid-column: auto; width: 100%; flex: auto; }
  .row-total { grid-column: 1; flex: auto; text-align: left; overflow-wrap: anywhere; }
  .row-fields > .btn-danger { grid-column: 2; justify-self: end; min-width: 0; min-height: 36px; }
  .row-fields > * { min-width: 0; }
  .child-picker-tabs > .tab { min-width: 0; padding-inline: 8px; }
  .child-picker-tabs { flex-wrap: wrap; }
  .child-preview { align-items: stretch; flex-direction: column; }
}
</style>
