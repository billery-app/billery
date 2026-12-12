<template>
  <Teleport to="body">
    <div v-if="isOpen" class="spotlight-overlay" @click.self="emit('close')">
      <div class="spotlight-container">
        <div class="spotlight-input-wrapper">
          <svg class="search-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
            <circle cx="11" cy="11" r="8"/>
            <path d="M21 21l-4.35-4.35"/>
          </svg>
          <input
            ref="searchInput"
            v-model="query"
            type="text"
            :placeholder="$t('spotlight.placeholder')"
            class="spotlight-input"
            @keydown.escape="emit('close')"
            @keydown.down.prevent="move(1)"
            @keydown.up.prevent="move(-1)"
            @keydown.enter="open(current)"
          />
          <button v-if="query" class="clear-btn" @click="query = ''">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
              <path d="M18 6L6 18M6 6l12 12"/>
            </svg>
          </button>
        </div>

        <div v-if="loading" class="spotlight-loading">
          <div class="spinner"></div>
          <span>{{ $t('search.running') }}</span>
        </div>

        <div v-else-if="error" class="spotlight-error">{{ error }}</div>

        <div v-else-if="groups.length" class="spotlight-results">
          <div v-for="group in groups" :key="group.title" class="result-group">
            <div class="result-group-header">
              <span class="group-icon">{{ group.icon }}</span>
              {{ $t(group.title) }}
            </div>
            <div
              v-for="(item, index) in group.items"
              :key="index"
              :class="['result-item', { active: current === item }]"
              @click="open(item)"
              @mouseenter="currentIndex = items.indexOf(item)"
            >
              <div class="result-item-main">
                <span class="result-name">{{ item.name }}</span>
                <span class="result-detail">{{ item.detail }}</span>
              </div>
              <span class="result-arrow">→</span>
            </div>
          </div>
        </div>

        <div v-else-if="lastQuery" class="spotlight-empty">
          {{ $t('spotlight.noResults', { query: lastQuery }) }}
        </div>

        <div v-else-if="tooShort" class="spotlight-hint">
          {{ $t('spotlight.minLength') }}
        </div>

        <div v-else class="spotlight-hint">
          {{ $t('spotlight.keys.press') }} <kbd>↑</kbd> <kbd>↓</kbd> {{ $t('spotlight.keys.navigate') }}, <kbd>Enter</kbd> {{ $t('spotlight.keys.select') }}, <kbd>Esc</kbd> {{ $t('spotlight.keys.close') }}
        </div>
      </div>
    </div>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, ref, useTemplateRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useSearch } from '@/composables/useSearch.ts'
import { spotlightGroups, type SpotlightItem } from '@/utils/searchResults.ts'

const props = defineProps<{ isOpen?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const router = useRouter()
const searchInput = useTemplateRef<HTMLInputElement>('searchInput')
const { query, result, loading, error, lastQuery, tooShort } = useSearch({ minLength: 2, delay: 150 })
const groups = computed(() => spotlightGroups(result.value))
const items = computed(() => groups.value.flatMap(group => group.items))
const currentIndex = ref(-1)
const current = computed(() => items.value[currentIndex.value])

// Focus the input as soon as the teleported overlay has been mounted.
watch(searchInput, input => input?.focus())
watch(() => props.isOpen, open => {
  if (!open) query.value = ''
})
watch(query, () => { currentIndex.value = -1 })

/** Arrow keys stop at the ends of the visible hits, starting with no selection. */
function move(step: -1 | 1) {
  const next = currentIndex.value + step
  if (next >= 0 && next < items.value.length) currentIndex.value = next
}

/** Enter without a highlighted hit leaves the search open. */
function open(item: SpotlightItem | undefined) {
  if (!item) return
  emit('close')
  router.push(item.target)
}
</script>

<style scoped>
.spotlight-overlay {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: var(--color-backdrop);
  display: flex;
  justify-content: center;
  padding-top: 15vh;
  z-index: 9999;
  animation: fadeIn 0.15s ease-out;
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

.spotlight-container {
  width: 100%;
  max-width: 680px;
  background: var(--color-surface);
  border-radius: 12px;
  box-shadow: var(--shadow-xl);
  overflow: hidden;
  max-height: 60vh;
  display: flex;
  flex-direction: column;
  animation: slideIn 0.2s ease-out;
}

@keyframes slideIn {
  from {
    opacity: 0;
    transform: translateY(-20px) scale(0.95);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.spotlight-input-wrapper {
  display: flex;
  align-items: center;
  padding: 16px 20px;
  border-bottom: 1px solid var(--color-border);
  gap: 12px;
}

.search-icon {
  width: 20px;
  height: 20px;
  color: var(--color-text-subtle);
  flex-shrink: 0;
}

.spotlight-input {
  flex: 1;
  border: none;
  outline: none;
  font-size: 18px;
  color: var(--color-text-strong);
  background: transparent;
}

.spotlight-input::placeholder {
  color: var(--color-text-subtle);
}

.clear-btn {
  width: 24px;
  height: 24px;
  padding: 4px;
  border: none;
  background: var(--color-surface-muted);
  border-radius: 50%;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.15s;
}

.clear-btn:hover {
  background: var(--color-border);
}

.clear-btn svg {
  width: 14px;
  height: 14px;
  color: var(--color-text-muted);
}

.spotlight-loading,
.spotlight-error,
.spotlight-empty,
.spotlight-hint {
  padding: 40px 20px;
  text-align: center;
  color: var(--color-text-muted);
}

.spotlight-error {
  color: var(--color-danger);
}

.spotlight-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
}

.spinner {
  width: 20px;
  height: 20px;
  border: 2px solid var(--color-border);
  border-top-color: var(--color-primary);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.spotlight-results {
  overflow-y: auto;
  flex: 1;
}

.result-group {
  padding: 8px 0;
}

.result-group-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 20px;
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-muted);
  text-transform: uppercase;
  letter-spacing: 0.05em;
}

.group-icon {
  font-size: 14px;
}

.result-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 20px;
  cursor: pointer;
  transition: background 0.1s;
}

.result-item:hover,
.result-item.active {
  background: var(--color-surface-muted);
}

.result-item-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.result-name {
  font-size: 14px;
  color: var(--color-text-strong);
}

.result-detail {
  font-size: 12px;
  color: var(--color-text-muted);
}

.result-arrow {
  color: var(--color-text-subtle);
  font-size: 16px;
  opacity: 0;
  transition: opacity 0.15s;
}

.result-item:hover .result-arrow,
.result-item.active .result-arrow {
  opacity: 1;
}

kbd {
  display: inline-block;
  padding: 2px 6px;
  font-size: 11px;
  font-family: monospace;
  background: var(--color-surface-muted);
  border: 1px solid var(--color-border);
  border-radius: 4px;
  box-shadow: 0 1px 0 var(--color-border);
}
</style>
