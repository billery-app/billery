<template>
  <div class="modal-backdrop" @click.self="emit('close')" @keydown.esc="emit('close')">
    <div class="modal-panel package-picker" role="dialog" aria-modal="true" aria-labelledby="package-picker-title">
      <h2 id="package-picker-title">{{ $t('catalog.packages.insertTitle') }}</h2>
      <input v-model="search" type="search" class="search-input" :placeholder="$t('common.search')" data-testid="package-search" />
      <div v-if="error" class="error" role="alert">{{ error }}</div>
      <p v-else-if="!items.length && !loading" class="empty-state">{{ $t('catalog.packages.empty') }}</p>
      <button
        v-for="pkg in items"
        :key="pkg.id"
        type="button"
        class="package"
        data-testid="package-take"
        @click="emit('take', pkg)"
      >
        <span class="package-name">{{ pkg.name }}<small v-if="pkg.description"> · {{ pkg.description }}</small></span>
        <span class="package-net">{{ formatCurrency(packageNet(pkg.lines)) }}</span>
        <span class="package-lines">{{ lineNames(pkg) }}</span>
      </button>
      <button v-if="hasNext" type="button" class="btn btn-secondary btn-small" :disabled="loading" @click="load(page + 1)">
        {{ $t('customerDetail.loadMore') }}
      </button>
      <div class="form-actions">
        <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.cancel') }}</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * Picks a service package (#143) to insert into the document being written: search, click. The
 * form turns the package into ordinary lines (`packageLines`); the document keeps no link to it.
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import packageAPI, { type ServicePackage } from '../../services/api/packageService.ts'
import { packageNet } from '../../utils/documents/packageLines.ts'
import { formatCurrency } from '../../utils/format.ts'

const emit = defineEmits<{ close: [], take: [pkg: ServicePackage] }>()

const { t } = useI18n()
const search = ref('')
const items = ref<ServicePackage[]>([])
const page = ref(0)
const hasNext = ref(false)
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
    const result = await packageAPI.list(next, search.value.trim())
    if (current !== request) return
    items.value = next === 0 ? result.items : [...items.value, ...result.items]
    hasNext.value = result.hasNext
    page.value = next
  } catch (err) {
    if (current === request) error.value = t('common.loadFailed', { reason: err instanceof Error ? err.message : String(err) })
  } finally {
    if (current === request) loading.value = false
  }
}

/** What the package inserts, in one line: the names of its top-level lines. */
function lineNames(pkg: ServicePackage): string {
  return (pkg.lines ?? []).map(line => line.itemName).filter(Boolean).join(', ')
}

watch(search, () => {
  clearTimeout(timer)
  timer = setTimeout(() => load(0), 300)
})

onMounted(() => load(0))
onBeforeUnmount(() => clearTimeout(timer))
</script>

<style scoped>
.package-picker { width: min(760px, 95vw); max-height: 90dvh; overflow: auto; }
.search-input { width: 100%; margin-bottom: var(--space-3); }
.package { display: grid; grid-template-columns: 1fr auto; gap: 2px var(--space-2); width: 100%; padding: 8px 4px; border: 0; border-bottom: 1px solid var(--color-border); background: transparent; color: inherit; font: inherit; text-align: left; cursor: pointer; }
.package:hover, .package:focus-visible { background: var(--color-primary-soft); }
.package-name small { color: var(--color-text-muted); }
.package-net { white-space: nowrap; }
.package-lines { grid-column: 1 / 3; color: var(--color-text-muted); font-size: var(--font-size-sm); }
</style>
