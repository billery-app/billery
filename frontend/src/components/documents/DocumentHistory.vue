<template>
  <details v-if="entries.length" class="history-section" data-testid="document-history">
    <summary>{{ $t('view.history', { count: entries.length }) }}</summary>
    <ol class="history-list">
      <li v-for="entry in entries" :key="entry.id" class="history-entry">
        <time class="history-date" :datetime="entry.actionDate">{{ formatDateTime(entry.actionDate) }}</time>
        <span class="history-action">{{ label(entry.action) }}</span>
        <span class="history-details">{{ details(entry) }}</span>
        <span v-if="entry.performedByName" class="history-actor">{{ entry.performedByName }}</span>
      </li>
    </ol>
  </details>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { components } from '../../api/schema'
import { useDocumentType } from '../../composables/useDocumentType.js'
import { formatDateTime } from '../../utils/format.ts'

/**
 * The history of a document in the document view (out of `DocumentViewModal`, #84): when, what,
 * the details and, in SaaS, who. Entries come from the backend in its order and are never rewritten
 * (GoBD), so this part only shows them.
 */
type HistoryEntry = components['schemas']['DocumentHistoryEntry']

const props = defineProps<{
  /** The entries, oldest first. */
  entries: HistoryEntry[]
  /** The document's type: names the status of older status entries. */
  documentTypeId: number
}>()

const { t, te } = useI18n()
const { statusText } = useDocumentType()

/**
 * The name of an action from the message files (`view.historyActions`); an action this version
 * does not know shows as "Sonstige Änderung", never as its key.
 */
function label(action: string | undefined): string {
  const key = `view.historyActions.${action ?? ''}`
  return action && te(key) ? t(key) : t('team.audit.other')
}

/**
 * The details of an entry. Older status changes hold only the id of the new status (`Status 3`);
 * those show the status name.
 */
function details(entry: HistoryEntry): string {
  const legacyStatus = /^Status (\d+)$/.exec(entry.notes ?? '')
  return legacyStatus ? statusText(props.documentTypeId, Number(legacyStatus[1])) : (entry.notes ?? '')
}
</script>

<style scoped>
.history-section {
  margin-bottom: 24px;
}

.history-section summary {
  cursor: pointer;
  font-weight: 600;
  color: var(--color-text-strong);
}

.history-list {
  list-style: none;
  margin: var(--space-2) 0 0;
  padding: 0;
  font-size: 0.9em;
}

.history-entry {
  position: relative;
  display: grid;
  grid-template-columns: 10em 10em minmax(0, 1fr) auto;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-1) 0 var(--space-1) var(--space-4);
  border-left: 2px solid var(--color-border);
}

.history-entry::before {
  content: '';
  position: absolute;
  left: -5px;
  top: 0.7em;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--color-text-muted);
}

.history-date {
  color: var(--color-text-muted);
}

.history-action {
  font-weight: 600;
  color: var(--color-text-strong);
}

.history-actor {
  color: var(--color-text-muted);
}

.history-details {
  color: var(--color-text);
  overflow-wrap: anywhere;
}

@media (max-width: 760px) {
  .history-entry {
    grid-template-columns: minmax(0, 1fr);
    gap: 0;
  }
}
</style>
