<template>
  <div class="modal-backdrop" @click.self="emit('close')" @keydown.esc="emit('close')">
    <div class="modal-panel earlier-items" role="dialog" aria-modal="true" aria-labelledby="earlier-items-title">
      <h2 id="earlier-items-title">{{ $t('items.earlier.title') }}</h2>
      <input v-model="search" type="search" class="search-input" :placeholder="$t('common.search')" data-testid="earlier-search" />
      <div v-if="error" class="error" role="alert">{{ error }}</div>
      <p v-else-if="!lines.length && !loading" class="empty-state">{{ $t('items.earlier.none') }}</p>
      <label v-for="(line, index) in lines" :key="index" class="line" data-testid="earlier-line">
        <input v-model="chosen" type="checkbox" :value="index" />
        <span class="line-name">{{ line.itemName }}<small v-if="line.itemDescription"> · {{ line.itemDescription }}</small></span>
        <span class="line-amount">{{ formatNumber(line.quantity) }} {{ line.unit }} × {{ formatCurrency(line.unitPrice) }}</span>
        <span class="line-source">{{ line.documentNumber }} · {{ formatDate(line.documentDate) }}</span>
      </label>
      <button v-if="lines.length < total" type="button" class="btn btn-secondary btn-small" :disabled="loading" data-testid="earlier-more" @click="load(page + 1)">
        {{ $t('customerDetail.loadMore') }}
      </button>
      <div class="form-actions">
        <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.cancel') }}</button>
        <button type="button" class="btn btn-primary" :disabled="!chosen.length" data-testid="earlier-take" @click="take">
          {{ $t('items.earlier.take', { count: chosen.length }) }}
        </button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * Lines the customer was offered or billed before, to put together into the document being
 * written: search, tick, take over (`GET /api/customers/{id}/items`, a page at a time). The taken
 * lines are new lines with the old name, quantity, unit, price and VAT rate; the form can change
 * them as any other line.
 */
import { onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { CustomerItemDto } from '@/api/types.js'
import customerAPI from '../../services/api/customerService.js'
import { formatCurrency, formatDate, formatNumber } from '../../utils/format.ts'

const props = defineProps<{
  /** The customer of the document. */
  customerId: number
}>()

const emit = defineEmits<{ close: [], take: [lines: CustomerItemDto[]] }>()

const PAGE_SIZE = 20

const { t } = useI18n()
const search = ref('')
const lines = ref<CustomerItemDto[]>([])
const chosen = ref<number[]>([])
const total = ref(0)
const page = ref(0)
const loading = ref(false)
const error = ref('')
let request = 0
let timer: ReturnType<typeof setTimeout> | undefined

/** Page 0 replaces the list (a new search), a later page is appended. */
async function load(next: number) {
  const current = ++request
  loading.value = true
  error.value = ''
  try {
    const response = await customerAPI.getItems(props.customerId, { q: search.value.trim(), page: next, size: PAGE_SIZE })
    if (current !== request) return
    lines.value = next === 0 ? response.data.items : [...lines.value, ...response.data.items]
    if (next === 0) chosen.value = []
    total.value = response.data.total
    page.value = next
  } catch (err) {
    if (current === request) error.value = t('common.loadFailed', { reason: err instanceof Error ? err.message : String(err) })
  } finally {
    if (current === request) loading.value = false
  }
}

watch(search, () => {
  clearTimeout(timer)
  timer = setTimeout(() => load(0), 300)
})

function take() {
  emit('take', [...chosen.value].sort((a, b) => a - b).map(index => lines.value[index]).filter(line => line !== undefined))
}

onMounted(() => load(0))
</script>

<style scoped>
.earlier-items { width: min(760px, 95vw); max-height: 90dvh; overflow: auto; }
.search-input { width: 100%; margin-bottom: var(--space-3); }
.line { display: grid; grid-template-columns: auto 1fr auto; gap: 2px var(--space-2); align-items: baseline; padding: 6px 0; border-bottom: 1px solid var(--color-border); }
.line-name small { color: var(--color-text-muted); }
.line-amount { white-space: nowrap; }
.line-source { grid-column: 2 / 4; color: var(--color-text-muted); font-size: var(--font-size-sm); }
</style>
