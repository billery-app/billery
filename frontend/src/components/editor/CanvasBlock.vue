<template>
  <div
    class="preview-block-wrapper"
    :class="{ selected, 'has-issue': hasIssue, 'drop-before': dropBefore, 'drop-after': dropAfter, 'empty-render': !html.trim() }"
    :data-index="index"
    draggable="true"
    @click.stop="emit('select')"
    @dragstart="emit('dragstart', $event)"
    @dragend="emit('dragend')"
  >
    <div class="block-label">{{ name }}</div>
    <div v-if="selected" class="block-actions" @click.stop>
      <button type="button" :disabled="index === 0" :title="$t('editor.upHint')" :aria-label="$t('editor.up')" @click="emit('move', index, index - 1)">↑</button>
      <button type="button" :disabled="last" :title="$t('editor.downHint')" :aria-label="$t('editor.down')" @click="emit('move', index, index + 1)">↓</button>
      <button type="button" :title="$t('editor.duplicateHint')" :aria-label="$t('editor.duplicate')" @click="emit('duplicate')">⧉</button>
      <button type="button" :title="$t('editor.removeHint')" :aria-label="$t('editor.remove')" @click="emit('remove')">✕</button>
    </div>
    <!-- eslint-disable vue/no-v-html -- reviewed, see the nosemgrep reason below -->
    <!-- nosemgrep: javascript.vue.security.audit.xss.templates.avoid-v-html.avoid-v-html -- block HTML built from escapeBlockData() output; ctx values are escaped in render(); the placeholder is escaped here -->
    <div class="preview-block" v-html="html || emptyHtml"></div>
    <!-- eslint-enable vue/no-v-html -->
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { escapeHtml } from '../../utils/sanitize.ts'

/**
 * One block on the template editor's page (out of `TemplateCanvas`, #84): its preview HTML under a
 * label with its name; selected, it gets buttons to move it up or down, duplicate or remove it. A
 * block that renders nothing (a note without text) shows a dashed placeholder instead.
 */
const props = defineProps<{
  name: string
  /** The block's preview HTML (escaped by its renderer). */
  html: string
  /** Its position in the block list. */
  index: number
  /** Whether it is the last block (it cannot move down). */
  last: boolean
  selected: boolean
  hasIssue: boolean
  /** Whether a drag would land before it, or (for the last block) after it. */
  dropBefore: boolean
  dropAfter: boolean
}>()

const emit = defineEmits<{
  select: []
  move: [from: number, to: number]
  duplicate: []
  remove: []
  dragstart: [event: DragEvent]
  dragend: []
}>()

const { t } = useI18n()

const emptyHtml = computed(
  () => `<div class="empty-block-hint">${escapeHtml(t('editor.emptyBlock', { name: props.name }))}</div>`
)
</script>

<style scoped>
.preview-block-wrapper {
  position: relative;
  border: 1px dashed transparent;
  border-radius: 3px;
  cursor: pointer;
  transition: border-color 0.15s, box-shadow 0.15s;
}

.preview-block-wrapper:hover {
  border-color: var(--color-primary-border);
}

.preview-block-wrapper.selected {
  border: 1px solid var(--color-primary);
  box-shadow: var(--shadow-focus);
}

.preview-block-wrapper.has-issue {
  border-color: var(--color-warning);
}

.preview-block-wrapper.drop-before::before,
.preview-block-wrapper.drop-after::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  height: 4px;
  border-radius: 2px;
  background: var(--color-primary);
  z-index: 5;
}

.preview-block-wrapper.drop-before::before {
  top: -4px;
}

.preview-block-wrapper.drop-after::after {
  bottom: -4px;
}

.block-label {
  position: absolute;
  top: 0;
  left: 0;
  transform: translateY(-100%);
  padding: 1px 6px;
  border-radius: 3px 3px 0 0;
  background: var(--color-primary);
  color: var(--color-on-primary);
  font: 600 10px/1.6 system-ui, sans-serif;
  display: none;
  z-index: 6;
  pointer-events: none;
}

.preview-block-wrapper:hover .block-label,
.preview-block-wrapper.selected .block-label {
  display: block;
}

.preview-block-wrapper:hover:not(.selected) .block-label {
  background: var(--color-primary-border);
}

.block-actions {
  position: absolute;
  top: 4px;
  right: 4px;
  display: flex;
  gap: 3px;
  z-index: 7;
}

.block-actions button {
  width: 26px;
  height: 26px;
  border: 1px solid var(--color-border-strong);
  border-radius: 5px;
  background: var(--color-surface);
  cursor: pointer;
  font-size: 13px;
  color: var(--color-text-strong);
  box-shadow: var(--shadow-sm);
}

.block-actions button:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.block-actions button:hover:not(:disabled) {
  background: var(--color-surface-muted);
}

.preview-block {
  min-height: 16px;
}

.preview-block :deep(.empty-block-hint) {
  padding: 8px;
  font: italic 12px system-ui, sans-serif;
  color: var(--color-text-subtle);
  border: 1px dashed var(--color-border);
  border-radius: 4px;
  margin: 6px 0;
}

@media (max-width: 900px) {
  .block-actions button {
    width: 32px;
    height: 32px;
  }
}
</style>
