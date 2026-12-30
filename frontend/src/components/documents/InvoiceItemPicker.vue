<template>
  <div v-if="open" class="child-picker">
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
</template>

<script setup lang="ts">
import { computed, inject, ref } from 'vue'
import { formatCurrency } from '../../utils/format.ts'
import { CATALOG_PRICE } from '../../utils/documents/customerPresets.ts'
import type { TreeItem } from '../../utils/documents/itemTree.ts'
import { linkedCatalogIds, partitionCatalogByIds, type CatalogArticle, type CatalogService, type DocumentItemLike } from '../../utils/documents/itemSuggestions.ts'

/** Stay mounted across openings to retain the active tab and pending selections. */
const props = defineProps<{
  open: boolean
  item: TreeItem
  articles: CatalogArticle[]
  services: CatalogService[]
  allItems: DocumentItemLike[]
  dismissedSuggestions: string[]
}>()
const emit = defineEmits<{ add: [child: TreeItem], close: [] }>()
const resolvePrice = inject(CATALOG_PRICE, null)

const childArticleGroups = computed(() =>
  partitionCatalogByIds(
    props.articles,
    linkedCatalogIds(props.allItems, props.articles, props.services, 'article', props.dismissedSuggestions)
  )
)

const childServiceGroups = computed(() =>
  partitionCatalogByIds(
    props.services,
    linkedCatalogIds(props.allItems, props.articles, props.services, 'service', props.dismissedSuggestions)
  )
)

const childTab = ref('custom')
const childArticleId = ref<number | ''>('')
const childArticle = ref<CatalogArticle | null>(null)
const childServiceId = ref<number | ''>('')
const childService = ref<CatalogService | null>(null)

function onChildArticleSelect() {
  childArticle.value = props.articles.find(a => a.id === childArticleId.value) || null
}

function onChildServiceSelect() {
  childService.value = props.services.find(s => s.id === childServiceId.value) || null
}

type Choice = ['article', CatalogArticle | null] | ['service', CatalogService | null]

/** Catalog additions clear both previews. Free text only hides the picker. */
function addCatalogChild(...[itemType, entry]: Choice) {
  if (!entry) return
  const base = itemType === 'article' ? entry.salesPrice : entry.hourlyRate
  emit('add', {
    itemType,
    itemId: entry.id,
    itemName: entry.name,
    itemDescription: entry.description,
    quantity: 1,
    unitPrice: resolvePrice ? resolvePrice(itemType, entry.id, base) : base,
    unit: entry.unit || (itemType === 'article' ? 'Stk' : 'Std'),
    taxRate: Number(entry.taxRate ?? 19),
    totalPrice: 0
  })
  closeChildPicker()
}

function addChildFromArticle() {
  addCatalogChild('article', childArticle.value)
}

function addChildFromService() {
  addCatalogChild('service', childService.value)
}

function addCustomChild() {
  emit('add', {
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
  emit('close')
}

function closeChildPicker() {
  emit('close')
  childArticleId.value = ''
  childArticle.value = null
  childServiceId.value = ''
  childService.value = null
}
</script>

<style scoped>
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

@media (max-width: 800px) {
  .child-selector select { font-size: 16px; }
  .child-picker-tabs > .tab { min-width: 0; padding-inline: 8px; }
  .child-picker-tabs { flex-wrap: wrap; }
  .child-preview { align-items: stretch; flex-direction: column; }
}
</style>
