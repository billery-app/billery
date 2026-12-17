<template>
  <div data-testid="packages-panel">
    <p class="packages-hint">{{ $t('catalog.packages.hint') }}</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div v-else-if="items.length" class="table-scroll" role="region" :aria-label="$t('catalog.packages.table')" tabindex="0">
      <table class="data-table">
        <thead>
          <tr>
            <th>{{ $t('common.columns.name') }}</th>
            <th>{{ $t('catalog.columns.description') }}</th>
            <th>{{ $t('catalog.packages.lines') }}</th>
            <th>{{ $t('catalog.packages.net') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="pkg in items"
            :key="pkg.id"
            class="clickable-row"
            tabindex="0"
            :aria-label="$t('catalog.packages.editNamed', { name: pkg.name })"
            data-testid="package-row"
            @click="edit(pkg)"
            @keydown.enter.prevent="edit(pkg)"
            @keydown.space.prevent="edit(pkg)"
          >
            <td>{{ pkg.name }}</td>
            <td>{{ pkg.description }}</td>
            <td>{{ packageLineCount(pkg.lines) }}</td>
            <td>{{ formatCurrency(packageNet(pkg.lines)) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else-if="!loading" class="empty-state">{{ search.trim() ? $t('catalog.packages.noMatch') : $t('catalog.packages.empty') }}</p>
    <div v-if="page || hasNext" class="pager">
      <button type="button" class="btn btn-small btn-secondary" :disabled="loading || !page" @click="load(page - 1)">{{ $t('common.previous') }}</button>
      <button type="button" class="btn btn-small btn-secondary" :disabled="loading || !hasNext" @click="load(page + 1)">{{ $t('common.next') }}</button>
    </div>
    <ServicePackageModal
      v-if="editing"
      :pkg="editing === 'new' ? null : editing"
      :articles="articles"
      :services="services"
      @close="editing = null"
      @saved="editing = null; load()"
      @deleted="editing = null; load()"
    />
  </div>
</template>

<script setup lang="ts">
/**
 * The catalog's packages tab (#143): a page of packages (server-side paging and search) with
 * their line count and net sum at current prices; a row opens the edit dialog.
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ArticleDto, ServiceDto } from '@/api/types.js'
import ServicePackageModal from './ServicePackageModal.vue'
import packageAPI, { type ServicePackage } from '../../services/api/packageService.ts'
import articleAPI from '../../services/api/articleService.js'
import { packageLineCount, packageNet } from '../../utils/documents/packageLines.ts'
import { formatCurrency } from '../../utils/format.ts'

const props = defineProps<{ search: string }>()

const { t } = useI18n()
const items = ref<ServicePackage[]>([])
const articles = ref<ArticleDto[]>([])
const services = ref<ServiceDto[]>([])
const page = ref(0)
const hasNext = ref(false)
const loading = ref(false)
const error = ref('')
const editing = ref<ServicePackage | 'new' | null>(null)
let request = 0
let timer: ReturnType<typeof setTimeout> | undefined

/** A later request wins; going back from an emptied last page shows the one before. */
async function load(index = page.value) {
  const current = ++request
  loading.value = true
  error.value = ''
  try {
    let result = await packageAPI.list(index, props.search.trim())
    if (index && !result.items.length) result = await packageAPI.list(--index, props.search.trim())
    if (current !== request) return
    items.value = result.items
    hasNext.value = result.hasNext
    page.value = index
  } catch (err) {
    if (current === request) error.value = t('common.loadFailed', { reason: err instanceof Error ? err.message : String(err) })
  } finally {
    if (current === request) loading.value = false
  }
}

/** The catalog the edit dialog chooses from. */
async function loadCatalog() {
  const [a, s] = await Promise.all([articleAPI.getArticles(), articleAPI.getServices()])
  articles.value = a.data
  services.value = s.data
}

function edit(pkg: ServicePackage) {
  editing.value = pkg
}

/** Opens the dialog for a new package. */
function create() {
  editing.value = 'new'
}

/** Opens the package with this id (a search hit, `?package=`). */
async function open(id: number) {
  try {
    editing.value = await packageAPI.get(id)
  } catch (err) {
    error.value = t('common.loadFailed', { reason: err instanceof Error ? err.message : String(err) })
  }
}

watch(() => props.search, () => {
  clearTimeout(timer)
  timer = setTimeout(() => load(0), 250)
})

onMounted(() => {
  load(0)
  loadCatalog().catch(err => { error.value = t('common.loadFailed', { reason: err instanceof Error ? err.message : String(err) }) })
})
onBeforeUnmount(() => clearTimeout(timer))
defineExpose({ create, open, load })
</script>

<style scoped>
.packages-hint { max-width: 80ch; margin: 0 0 var(--space-3); color: var(--color-text-muted); font-size: var(--font-size-sm); line-height: 1.5; }
.empty-state { padding: 20px; text-align: center; color: var(--color-text-muted); }
.error { color: var(--color-danger); }
.pager { display: flex; gap: 8px; justify-content: flex-end; margin-top: 12px; }
</style>
