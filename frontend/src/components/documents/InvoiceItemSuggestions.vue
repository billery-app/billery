<template>
  <div
    v-if="rowSuggestions.length"
    class="item-suggestions"
    role="region"
    :aria-label="$t('items.suggestionRegion')"
    data-testid="item-suggestions"
    data-tour="item-suggestions"
  >
    <span class="suggestion-prefix">{{ $t('items.suggestionPrefix') }}</span>
    <div
      v-for="suggestion in rowSuggestions"
      :key="suggestion.key"
      class="suggestion-chip"
      data-testid="item-suggestion"
    >
      <span class="suggestion-label">
        <strong class="suggestion-name">{{ suggestion.name }}</strong>
        <span class="suggestion-price">{{ formatSuggestionPrice(suggestion) }}<template v-if="suggestion.usage"> · {{ $t('items.companionUsage', suggestion.usage) }}</template></span>
      </span>
      <div class="suggestion-actions">
        <button
          type="button"
          class="btn btn-small btn-primary"
          data-testid="suggestion-add"
          @click="emit('add', suggestion)"
        >{{ $t('items.add') }}</button>
        <button
          v-if="canHaveChildren"
          type="button"
          class="btn btn-small btn-secondary"
          data-testid="suggestion-add-sub"
          @click="emit('add-sub', suggestion)"
        >{{ $t('items.addAsSub') }}</button>
        <button
          type="button"
          class="suggestion-dismiss"
          :title="$t('items.dismissSuggestion')"
          :aria-label="$t('items.dismissSuggestion')"
          data-testid="suggestion-dismiss"
          @click="emit('dismiss-suggestion', suggestion.key)"
        >×</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { formatCurrency } from '../../utils/format.ts'
import type { ItemSuggestion } from '../../utils/documents/itemSuggestions.ts'

defineProps<{ rowSuggestions: ItemSuggestion[], canHaveChildren: boolean }>()
const emit = defineEmits<{
  add: [suggestion: ItemSuggestion]
  'add-sub': [suggestion: ItemSuggestion]
  'dismiss-suggestion': [key: string]
}>()
const { t } = useI18n()

/** Services show the hourly rate alongside the suggestion. */
function formatSuggestionPrice(suggestion: ItemSuggestion) {
  const formatted = formatCurrency(suggestion.unitPrice)
  return suggestion.itemType === 'service'
    ? t('items.perHour', { rate: formatted })
    : `(${formatted})`
}
</script>

<style scoped>
.item-suggestions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-2);
  padding: var(--space-2) var(--space-3);
  background: var(--color-primary-soft);
  border: 1px solid var(--color-primary-border);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-sm);
}

.suggestion-prefix {
  color: var(--color-text-muted);
  font-weight: var(--font-weight-medium);
}

.suggestion-chip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  flex: 1 1 220px;
  min-width: 0;
  padding: var(--space-1) var(--space-2);
  background: var(--color-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.suggestion-label {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1);
  min-width: 0;
  color: var(--color-text);
  overflow-wrap: anywhere;
}

.suggestion-name {
  font-weight: var(--font-weight-semibold);
}

.suggestion-price {
  color: var(--color-text-muted);
  font-variant-numeric: tabular-nums;
}

.suggestion-actions {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
}

.suggestion-dismiss {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  cursor: pointer;
  padding: 2px 6px;
  border-radius: var(--radius-sm);
  font-size: var(--font-size-md);
  line-height: 1;
}

.suggestion-dismiss:hover,
.suggestion-dismiss:focus-visible {
  background: var(--color-surface-muted);
  color: var(--color-text);
}
</style>
