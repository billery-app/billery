<template>
  <form class="unbilled-form" data-testid="unbilled-form" @submit.prevent="save">
    <select v-if="!form.id" :aria-label="$t('unbilled.fromCatalog')" data-testid="unbilled-catalog" @change="pick(inputValue($event))">
      <option value="">{{ $t('unbilled.fromCatalog') }}</option>
      <option v-for="entry in catalog" :key="entry.key" :value="entry.key">{{ entry.label }}</option>
    </select>
    <input v-model="form.itemName" required :placeholder="$t('items.name')" data-testid="unbilled-name" />
    <AmountInput v-model="form.quantity" :scale="4" :placeholder="$t('items.quantity')" data-testid="unbilled-quantity" />
    <input v-model="form.unit" class="unit" :placeholder="$t('items.unit')" />
    <AmountInput v-model="form.unitPrice" :scale="2" :placeholder="$t('items.price')" data-testid="unbilled-price" />
    <input v-model="form.workDate" type="date" :aria-label="$t('unbilled.workDate')" />
    <div class="form-actions">
      <button type="button" class="btn btn-secondary btn-small" @click="emit('cancel')">{{ $t('common.cancel') }}</button>
      <button type="submit" class="btn btn-primary btn-small" :disabled="saving || !form.itemName?.trim()" data-testid="unbilled-save">{{ $t('common.save') }}</button>
    </div>
  </form>
</template>

<script setup lang="ts">
/**
 * Notes or changes one piece of unbilled work: what (free, or taken from the catalog with its price
 * and unit), how much, at which price, on which day. A new row starts as one unit of today.
 */
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { UnbilledItemDto } from '@/api/types.js'
import type { CatalogArticleLike, CatalogServiceLike } from '../../utils/documents/formItems.ts'
import { catalogLine } from '../../utils/documents/formItems.ts'
import { inputValue } from '../../utils/dom.ts'
import { showToast } from '../../composables/useToast.ts'
import unbilledAPI from '../../services/api/unbilledService.ts'
import AmountInput from '../documents/AmountInput.vue'

const props = defineProps<{
  /** The row to change, or an empty object for a new one. */
  item: UnbilledItemDto
  customerId: number
  articles: CatalogArticleLike[]
  services: CatalogServiceLike[]
}>()

const emit = defineEmits<{ cancel: [], saved: [item: UnbilledItemDto] }>()

const { t } = useI18n()
const today = new Date().toISOString().slice(0, 10)
const form = ref<UnbilledItemDto>({ itemType: 'service', itemId: 0, quantity: 1, unitPrice: 0, workDate: today, ...props.item })
const saving = ref(false)

const catalog = computed(() => [
  ...props.services.map(entry => ({ key: `service:${entry.id}`, label: entry.name ?? '' })),
  ...props.articles.map(entry => ({ key: `article:${entry.id}`, label: entry.name ?? '' }))
])

/** Takes name, description, unit, price and VAT rate of a catalog entry. */
function pick(key: string) {
  if (!key) return
  const [kind, id] = key.split(':')
  const line = kind === 'article'
    ? catalogLine('article', props.articles.find(entry => String(entry.id) === id) ?? {})
    : catalogLine('service', props.services.find(entry => String(entry.id) === id) ?? {})
  Object.assign(form.value, {
    itemType: line.itemType, itemId: line.itemId, itemName: line.itemName, itemDescription: line.itemDescription,
    unit: line.unit, unitPrice: Number(line.unitPrice ?? 0), taxRate: line.taxRate
  })
}

async function save() {
  saving.value = true
  try {
    const body = { ...form.value, customerId: props.customerId }
    emit('saved', form.value.id ? await unbilledAPI.update(form.value.id, body) : await unbilledAPI.create(body))
  } catch (err) {
    showToast(t('unbilled.saveFailed', { reason: err instanceof Error ? err.message : String(err) }), { kind: 'error' })
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.unbilled-form { display: flex; flex-wrap: wrap; gap: var(--space-2); align-items: center; margin: var(--space-2) 0; }
.unbilled-form .unit { width: 6em; }
.unbilled-form .form-actions { margin-left: auto; }
</style>
