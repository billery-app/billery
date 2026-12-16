<template>
  <div class="modal-backdrop" @click.self="emit('close')" @keydown.esc="emit('close')">
    <div class="modal-panel unbilled-items" role="dialog" aria-modal="true" aria-labelledby="unbilled-items-title">
      <h2 id="unbilled-items-title">{{ $t('unbilled.takeTitle') }}</h2>
      <div v-if="error" class="error" role="alert">{{ error }}</div>
      <p v-else-if="!rows.length && !loading" class="empty-state">{{ $t('unbilled.none') }}</p>
      <label v-for="row in rows" :key="row.id" class="line" data-testid="unbilled-take-row">
        <input v-model="chosen" type="checkbox" :value="row.id" />
        <span class="line-name">{{ row.itemName }}<small v-if="row.itemDescription"> · {{ row.itemDescription }}</small></span>
        <span class="line-amount">{{ formatNumber(row.quantity) }} {{ row.unit }} × {{ formatCurrency(row.unitPrice) }}</span>
        <span class="line-source">{{ formatDate(row.workDate) }}</span>
      </label>
      <button v-if="loaded < total" type="button" class="btn btn-secondary btn-small" :disabled="loading" @click="load(page + 1)">
        {{ $t('customerDetail.loadMore') }}
      </button>
      <div class="form-actions">
        <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.cancel') }}</button>
        <button type="button" class="btn btn-secondary" :disabled="!rows.length" @click="chosen = rows.map(row => Number(row.id))">{{ $t('unbilled.takeAll') }}</button>
        <button type="button" class="btn btn-primary" :disabled="!chosen.length" data-testid="unbilled-take" @click="take">
          {{ $t('items.earlier.take', { count: chosen.length }) }}
        </button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * The customer's open work (offene Posten), to bill on the invoice being written: tick, take over.
 * Each taken row becomes a line that carries its `unbilledItemId`; saving the document marks the row
 * as billed. Rows already on the form are left out.
 */
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { UnbilledItemDto } from '@/api/types.js'
import unbilledAPI from '../../services/api/unbilledService.ts'
import { formatCurrency, formatDate, formatNumber } from '../../utils/format.ts'

const props = defineProps<{
  /** The customer of the document. */
  customerId: number
  /** Rows the form already bills. */
  taken: readonly number[]
}>()

const emit = defineEmits<{ close: [], take: [rows: UnbilledItemDto[]] }>()

const PAGE_SIZE = 50

const { t } = useI18n()
const all = ref<UnbilledItemDto[]>([])
const chosen = ref<number[]>([])
const total = ref(0)
const page = ref(0)
const loading = ref(false)
const error = ref('')

const rows = computed(() => all.value.filter(row => !props.taken.includes(Number(row.id))))
const loaded = computed(() => all.value.length)

async function load(next: number) {
  loading.value = true
  try {
    const result = await unbilledAPI.list(props.customerId, 'open', next, PAGE_SIZE)
    all.value = [...(next === 0 ? [] : all.value), ...(result.items ?? [])]
    total.value = result.total ?? 0
    page.value = next
  } catch (err) {
    error.value = t('common.loadFailed', { reason: err instanceof Error ? err.message : String(err) })
  } finally {
    loading.value = false
  }
}

function take() {
  emit('take', rows.value.filter(row => chosen.value.includes(Number(row.id))))
}

onMounted(() => load(0))
</script>

<style scoped>
.unbilled-items { width: min(760px, 95vw); max-height: 90dvh; overflow: auto; }
.line { display: grid; grid-template-columns: auto 1fr auto; gap: 2px var(--space-2); align-items: baseline; padding: 6px 0; border-bottom: 1px solid var(--color-border); }
.line-name small { color: var(--color-text-muted); }
.line-amount { white-space: nowrap; }
.line-source { grid-column: 2 / 4; color: var(--color-text-muted); font-size: var(--font-size-sm); }
</style>
