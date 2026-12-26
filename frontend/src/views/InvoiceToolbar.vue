<template>
  <div class="doc-type-tabs" role="group" :aria-label="$t('documents.type')">
    <button
      v-for="tab in documentTypeTabs"
      :key="tab.key"
      :data-tour="`doc-tab-${tab.key}`"
      :class="['tab-btn', { active: documentTypeTab === tab.key }]"
      :aria-pressed="documentTypeTab === tab.key"
      @click="emit('switch', tab.key)"
    >{{ tab.label }}</button>
  </div>
  <label class="mobile-doc-type-picker" for="mobile-document-type">
    <span>{{ $t('documents.type') }}</span>
    <select
      id="mobile-document-type"
      data-tour="doc-type-picker"
      data-testid="mobile-document-type"
      :value="documentTypeTab"
      @change="emit('switch', inputValue($event))"
    >
      <option v-for="tab in documentTypeTabs" :key="tab.key" :value="tab.key">{{ tab.label }}</option>
    </select>
  </label>
  <h1 class="page-heading nav-destination-page-title">
    <span class="page-heading-desktop">{{ pageTitle }}</span>
    <span class="page-heading-mobile">{{ $t('nav.documents') }}</span>
  </h1>
  <div class="tabs">
    <button :class="['tab-btn', { active: !showArchived }]" @click="showArchived = false">{{ $t('documents.active') }}</button>
    <button :class="['tab-btn', { active: showArchived }]" @click="showArchived = true">{{ $t('documents.archive') }}</button>
  </div>
  <div class="filters">
    <input v-model="searchQuery" type="text" :placeholder="$t('common.search')" class="search-input" />
    <select v-model="selectedYear" class="year-select">
      <option value="">{{ $t('documents.allYears') }}</option>
      <option v-for="year in availableYears" :key="year" :value="year">{{ year }}</option>
    </select>
    <select v-model="selectedFilter" class="filter-select">
      <option v-for="opt in filterOptions" :key="opt.value" :value="opt.value" :title="opt.hint">{{ opt.label }}</option>
    </select>
    <button v-if="tenantWritable() && !showArchived" class="btn btn-primary" data-tour="document-new" @click="emit('create')">{{ newButtonLabel }}</button>
  </div>
</template>

<script setup lang="ts">
import { tenantWritable } from '../services/platform/session.js'
import { inputValue } from '../utils/dom.ts'

/** The view owns filter values and handles tab changes, including resetting the status. */
defineProps<{
  documentTypeTabs: { key: string, label: string }[]
  documentTypeTab: string
  pageTitle: string
  newButtonLabel: string
  availableYears: number[]
  filterOptions: { value: string, label: string, hint?: string }[]
}>()
const emit = defineEmits<{ switch: [key: string], create: [] }>()
const showArchived = defineModel<boolean>('showArchived', { required: true })
const searchQuery = defineModel<string>('searchQuery', { required: true })
const selectedYear = defineModel<number | ''>('selectedYear', { required: true })
const selectedFilter = defineModel<string>('selectedFilter', { required: true })
</script>

<style scoped>
.page-heading { min-width: 0; }
.page-heading-mobile { display: none; }
.mobile-doc-type-picker { display: none; }
.tabs { display: flex; gap: 10px; margin-bottom: 20px; }
.doc-type-tabs { display: flex; justify-content: center; gap: 0; margin-bottom: 24px; background: var(--color-surface-muted); border-radius: 12px; padding: 4px; max-width: 500px; margin-left: auto; margin-right: auto; }
.doc-type-tabs .tab-btn { padding: 12px 28px; border: none; background: transparent; cursor: pointer; border-radius: 10px; font-size: 15px; font-weight: 600; color: var(--color-text-muted); transition: all 0.2s; }
.doc-type-tabs .tab-btn:hover { color: var(--color-text-strong); background: color-mix(in srgb, var(--color-surface) 50%, transparent); }
.doc-type-tabs .tab-btn.active { background: var(--color-surface); color: var(--color-primary); box-shadow: var(--shadow-md); }
.tab-btn { padding: 10px 20px; border: 1px solid var(--color-border-strong); background: var(--color-surface); cursor: pointer; border-radius: 4px 4px 0 0; }
.tab-btn.active { background: var(--color-primary); color: var(--color-on-primary); border-color: var(--color-primary); }
.filters { display: flex; gap: 15px; margin-bottom: 20px; align-items: center; }
.search-input { flex: 1; max-width: 250px; padding: 8px 12px; border: 1px solid var(--color-border-strong); border-radius: 4px; font-size: 14px; }
.year-select { padding: 8px 12px; border: 1px solid var(--color-border-strong); border-radius: 4px; font-size: 14px; background: var(--color-surface); }
.filter-select { width: 12.5rem; padding: 8px 12px; border: 1px solid var(--color-border-strong); border-radius: 4px; font-size: 14px; background: var(--color-surface); }
@media (max-width: 600px) {
  .doc-type-tabs { display: none; }
  .mobile-doc-type-picker { display: flex; flex-direction: column; gap: 6px; width: 100%; min-width: 0; margin: 0 0 14px; color: var(--color-text-strong); font-size: 14px; font-weight: 600; }
  .mobile-doc-type-picker select { box-sizing: border-box; width: 100%; max-width: 100%; min-width: 0; min-height: 44px; padding: 9px 12px; border: 1px solid var(--color-border-strong); border-radius: 6px; background: var(--color-surface); color: var(--color-text); font: inherit; font-size: 16px; }
  .page-heading { margin-bottom: 14px; font-size: 1.5rem; line-height: 1.2; overflow-wrap: anywhere; }
  .page-heading-desktop { display: none; }
  .page-heading-mobile { display: inline; }
  .filters { flex-wrap: wrap; gap: 10px; }
  .search-input { flex: 1 1 100%; max-width: none; }
  .year-select, .filter-select { flex: 1 1 calc(50% - 5px); min-width: 0; }
  .filters .btn-primary { flex: 1 1 100%; min-height: 42px; }
  .tabs { flex-wrap: wrap; }
}
</style>
