<template>
  <section class="widget full-width jobs">
    <div class="heading">
      <h2>{{ $t('postCalc.title') }}</h2>
      <button type="button" class="btn btn-secondary" :aria-expanded="expanded" @click="expanded = !expanded">
        {{ $t(expanded ? 'postCalc.hide' : 'postCalc.show') }}
      </button>
    </div>
    <div v-if="expanded" class="content">
      <p>{{ $t('postCalc.period', { from: formatDate(range.from), to: formatDate(range.to) }) }}</p>
      <p v-if="loading" role="status">{{ $t('common.loading') }}</p>
      <p v-else-if="error" role="alert" class="notice notice-error">{{ error }}</p>
      <p v-else-if="!jobs?.items?.length">{{ $t('postCalc.empty') }}</p>
      <template v-else>
        <div v-for="job in jobs.items" :key="job.planId" class="job">
          <button type="button" class="row" :aria-expanded="selected === job.planId" @click="toggle(job.planId)">
            <span class="customer">
              <strong>{{ job.customer }}</strong>
              <span>{{ job.planNumber }} · {{ formatDate(job.lastInvoiceDate) }}</span>
              <small>{{ $t(job.settled ? 'postCalc.settled' : 'postCalc.interim') }} · {{ $t('postCalc.count', job.invoiceCount ?? 0) }}</small>
            </span>
            <span>{{ $t('postCalc.planned') }}<strong>{{ formatCurrency(job.planned) }}</strong></span>
            <span>{{ $t('postCalc.invoiced') }}<strong>{{ formatCurrency(job.invoiced) }}</strong></span>
            <span>{{ $t('postCalc.delta') }}<strong>{{ formatCurrency(job.difference) }}</strong></span>
            <span>{{ $t('postCalc.margin') }}<strong>{{ formatCurrency(job.articleMargin) }}</strong></span>
            <span class="link">{{ $t(selected === job.planId ? 'postCalc.less' : 'postCalc.details') }}</span>
          </button>
          <PostCalculationDetail v-if="job.planId && selected === job.planId" :plan-id="job.planId" embedded />
        </div>
      </template>
      <div v-if="page || jobs?.hasMore" class="pager">
        <button type="button" class="btn btn-secondary" :disabled="loading || !page" @click="page--">{{ $t('common.previous') }}</button>
        <button type="button" class="btn btn-secondary" :disabled="loading || !jobs?.hasMore" @click="page++">{{ $t('common.next') }}</button>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { components } from '../../api/schema.d.ts'
import { apiClient } from '../../services/platform/baseService.js'
import { formatCurrency, formatDate } from '../../utils/format.ts'
import PostCalculationDetail from './PostCalculationDetail.vue'

const props = defineProps<{ range: { from: string, to: string }, revision?: number }>()
const { t } = useI18n()
const expanded = ref(false)
const page = ref(0)
const selected = ref<number>()
const jobs = ref<components['schemas']['PostCalculationPage']>()
const loading = ref(false)
const error = ref('')

function toggle(id?: number) {
  selected.value = selected.value === id ? undefined : id
}

/** Follow the dashboard period and cancel requests when the period or page changes. */
watch(() => props.range, () => { page.value = 0 })
watch([expanded, page, () => props.range, () => props.revision], async (_, __, invalidate) => {
  selected.value = undefined
  jobs.value = undefined
  if (!expanded.value) return
  const request = new AbortController()
  invalidate(() => request.abort())
  loading.value = true
  error.value = ''
  try {
    const response = await apiClient.get<components['schemas']['PostCalculationPage']>('/invoices/post-calculations', {
      params: { ...props.range, page: page.value }, signal: request.signal
    })
    if (!request.signal.aborted) jobs.value = response.data
  } catch (err) {
    if (!request.signal.aborted) error.value = t('common.loadFailed', { reason: (err as Error).message })
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
})
</script>

<style scoped>
.jobs { container-type: inline-size; margin-top: 24px; }
.heading, .pager { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); flex-wrap: wrap; }
.heading { background: var(--color-surface-subtle); padding: var(--space-3) var(--space-4); }
h2 { margin: 0; font-size: 1.1em; color: var(--color-text-strong); }
.content { padding: 0 var(--space-4) var(--space-3); color: var(--color-text-strong); }
.content > p { margin: var(--space-3) 0; }
.job { border-top: 1px solid var(--color-border); }
.row {
  display: grid;
  width: 100%;
  grid-template-columns: minmax(0, 1.7fr) repeat(4, minmax(0, 1fr)) auto;
  gap: var(--space-3);
  align-items: center;
  font: inherit;
  font-size: .9rem;
  font-variant-numeric: tabular-nums;
  background: var(--color-surface);
  color: inherit;
  border: none;
  padding: var(--space-4) var(--space-2);
  text-align: right;
  overflow-wrap: anywhere;
  cursor: pointer;
}
.row:hover, .row[aria-expanded="true"] { background: var(--color-primary-soft); }
strong, small { display: block; }
strong { color: var(--color-text); margin: var(--space-1) 0; font-size: 1rem; }
.customer { text-align: left; }
.link { color: var(--color-primary-hover); }
@container (max-width: 46rem) {
  .row { grid-template-columns: repeat(2, minmax(0, 1fr)); text-align: left; }
  .customer, .link { grid-column: 1 / -1; }
}
</style>
