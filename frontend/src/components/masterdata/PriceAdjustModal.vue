<template>
  <div class="modal-backdrop" @click.self="emit('close')" @keydown.esc="emit('close')">
    <div class="modal-panel price-adjust" role="dialog" aria-modal="true" aria-labelledby="price-adjust-title">
      <h2 id="price-adjust-title">{{ $t('catalog.priceAdjust.title') }}</h2>
      <p class="intro">{{ $t('catalog.priceAdjust.intro') }}</p>
      <div class="settings">
        <label class="form-group">
          {{ $t('catalog.priceAdjust.percent') }}
          <input v-model="percentText" type="text" inputmode="decimal" data-testid="price-percent" @input="preview = null" />
        </label>
        <label class="form-group">
          {{ $t('catalog.priceAdjust.rounding') }}
          <select v-model="rounding" data-testid="price-rounding" @change="preview = null">
            <option v-for="option in ROUNDINGS" :key="option" :value="option">{{ $t(`catalog.priceAdjust.roundings.${option}`) }}</option>
          </select>
        </label>
      </div>
      <div v-for="group in groups" :key="group.key" class="group">
        <div class="group-head">
          <h3>{{ $t(group.label) }}</h3>
          <button type="button" class="btn btn-secondary btn-small" @click="selectAll(group.key, true)">{{ $t('catalog.priceAdjust.all') }}</button>
          <button type="button" class="btn btn-secondary btn-small" @click="selectAll(group.key, false)">{{ $t('catalog.priceAdjust.none') }}</button>
        </div>
        <label v-for="entry in group.entries" :key="entry.id" class="entry">
          <input v-model="selected[group.key]" type="checkbox" :value="entry.id" :data-testid="`price-${group.key}-${entry.id}`" @change="preview = null" />
          <span class="entry-name">{{ entry.name }}</span>
          <span class="entry-price">{{ formatCurrency(entry.price) }}</span>
          <span v-if="previewOf(group.key, entry.id)" class="entry-after" data-testid="price-after">→ {{ formatCurrency(previewOf(group.key, entry.id)?.after) }}</span>
        </label>
      </div>
      <div v-if="error" class="error" role="alert">{{ error }}</div>
      <div class="form-actions">
        <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.cancel') }}</button>
        <button type="button" class="btn btn-secondary" :disabled="busy" data-testid="price-preview" @click="run(false)">{{ $t('catalog.priceAdjust.preview') }}</button>
        <button type="button" class="btn btn-primary" :disabled="busy || !preview" data-testid="price-apply" @click="run(true)">
          {{ $t('catalog.priceAdjust.apply', { count: selectedCount }) }}
        </button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * Raises or lowers the sales prices of chosen articles and services by a percentage (catalog →
 * "Preise anpassen"). The server computes the preview and the change the same way
 * (`CatalogPriceAdjustment`); "ändern" is offered only for the preview on screen.
 */
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import articleAPI from '../../services/api/articleService.js'
import { showToast } from '../../composables/useToast.ts'
import { evaluateAmount } from '../../utils/documents/amountExpression.ts'
import { formatCurrency } from '../../utils/format.ts'

type GroupKey = 'articles' | 'services'
type Rounding = 'CENT' | 'TEN_CENTS' | 'HALF_EURO' | 'EURO'
interface Change { id: number, name: string, before: number, after: number }
interface Entry { id: number, name: string, price: number }

const ROUNDINGS: readonly Rounding[] = ['CENT', 'TEN_CENTS', 'HALF_EURO', 'EURO']

const emit = defineEmits<{ close: [], applied: [] }>()

const { t } = useI18n()
const articles = ref<Entry[]>([])
const services = ref<Entry[]>([])
const selected = ref<Record<GroupKey, number[]>>({ articles: [], services: [] })
const percentText = ref('3')
const rounding = ref<Rounding>('CENT')
const preview = ref<Record<GroupKey, Change[]> | null>(null)
const busy = ref(false)
const error = ref('')

const groups = computed(() => [
  { key: 'services' as const, label: 'catalog.services', entries: services.value },
  { key: 'articles' as const, label: 'catalog.articles', entries: articles.value }
])
const selectedCount = computed(() => selected.value.articles.length + selected.value.services.length)

function selectAll(key: GroupKey, on: boolean) {
  selected.value[key] = on ? (key === 'articles' ? articles.value : services.value).map(entry => entry.id) : []
  preview.value = null
}

function previewOf(key: GroupKey, id: number): Change | undefined {
  return preview.value?.[key].find(change => change.id === id)
}

/** The percentage as typed ("3", "2,5", "-10"); a leading minus lowers the prices. */
function percent(): number | null {
  const text = percentText.value.trim()
  const negative = text.startsWith('-') || text.startsWith('−')
  const result = evaluateAmount(negative ? text.slice(1) : text, 2)
  return result.ok ? (negative ? -result.value : result.value) : null
}

async function run(apply: boolean) {
  error.value = ''
  const value = percent()
  if (selectedCount.value === 0 || value === null) {
    error.value = t(value === null ? 'errors.request.priceAdjustmentInvalid' : 'catalog.priceAdjust.noSelection')
    return
  }
  busy.value = true
  try {
    const response = await articleAPI.adjustPrices({
      articleIds: selected.value.articles,
      serviceIds: selected.value.services,
      percent: value,
      rounding: rounding.value,
      apply
    })
    preview.value = { articles: response.data.articles, services: response.data.services }
    if (apply) {
      showToast(t('catalog.priceAdjust.applied', { count: selectedCount.value }))
      emit('applied')
    }
  } catch (err) {
    error.value = t('catalog.priceAdjust.failed', { reason: err instanceof Error ? err.message : String(err) })
  } finally {
    busy.value = false
  }
}

onMounted(async () => {
  try {
    const [articleResponse, serviceResponse] = await Promise.all([articleAPI.getArticles(), articleAPI.getServices()])
    // the catalog's DTOs: an article's sales price, a service's hourly rate (its price)
    articles.value = articleResponse.data.map(a => ({ id: a.id ?? 0, name: a.name ?? '', price: a.salesPrice ?? 0 }))
    services.value = serviceResponse.data.map(s => ({ id: s.id ?? 0, name: s.name ?? '', price: s.hourlyRate ?? 0 }))
  } catch (err) {
    error.value = t('common.loadFailed', { reason: err instanceof Error ? err.message : String(err) })
  }
})
</script>

<style scoped>
.price-adjust { width: min(640px, 95vw); max-height: 90dvh; overflow: auto; }
.intro { color: var(--color-text-muted); margin: 0 0 var(--space-3); }
.settings { display: flex; gap: var(--space-3); flex-wrap: wrap; }
.group-head { display: flex; align-items: center; gap: var(--space-2); margin-top: var(--space-3); }
.group-head h3 { margin: 0; flex: 1; font-size: var(--font-size-md); }
.entry { display: flex; align-items: center; gap: var(--space-2); padding: 4px 0; }
.entry-name { flex: 1; }
.entry-price { color: var(--color-text-muted); white-space: nowrap; }
.entry-after { font-weight: var(--font-weight-semibold); white-space: nowrap; }
</style>
