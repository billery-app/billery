<template>
  <div v-if="issues.length" class="issues-bar" role="status">
    <button
      v-for="(issue, i) in issues"
      :key="i"
      type="button"
      class="issue"
      :class="issue.level"
      @click="issue.blockId && emit('select', issue.blockId)"
    >
      <span class="issue-icon">{{ issue.level === 'error' ? '⛔' : '⚠' }}</span>{{ issue.message }}
    </button>
  </div>
</template>

<script setup lang="ts">
/**
 * The problems of a template below the editor's page (out of `TemplateCanvas`, #84): errors block
 * saving, warnings are hints. Each is a button; one that belongs to a block selects it.
 */

/** A problem of the template (`validateBlocks`). */
export interface CanvasIssue {
  level: 'error' | 'warning'
  message: string
  blockId?: string | null
}

defineProps<{
  issues: CanvasIssue[]
}>()

const emit = defineEmits<{
  /** The block a problem belongs to. */
  select: [blockId: string]
}>()
</script>

<style scoped>
.issues-bar {
  max-height: 110px;
  overflow-y: auto;
  padding: 6px 12px;
  background: var(--color-surface);
  border-top: 1px solid var(--color-border);
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.issue {
  display: flex;
  gap: 6px;
  align-items: baseline;
  border: none;
  background: none;
  text-align: left;
  font-size: 12px;
  padding: 3px 4px;
  border-radius: 4px;
  cursor: pointer;
}

.issue:hover {
  background: var(--color-surface-subtle);
}

.issue.error {
  color: var(--color-danger-hover);
}

.issue.warning {
  color: var(--color-warning-text);
}

.issue-icon {
  flex-shrink: 0;
}

@media (max-width: 900px) {
  .issues-bar {
    max-height: 88px;
  }
}
</style>
