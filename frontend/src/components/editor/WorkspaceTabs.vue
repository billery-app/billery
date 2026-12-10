<template>
  <div class="mobile-workspace-tabs" data-tour="editor-workspace-tabs" role="tablist" :aria-label="$t('editor.workspace')">
    <button
      v-for="tab in tabs"
      :key="tab.workspace"
      type="button"
      role="tab"
      :aria-controls="tab.panel"
      :aria-selected="modelValue === tab.workspace"
      :class="{ active: modelValue === tab.workspace }"
      :disabled="tab.workspace === 'settings' && !hasSelection"
      @click="emit('update:modelValue', tab.workspace)"
    >{{ $t(tab.label) }}</button>
  </div>
</template>

<script setup lang="ts">
import type { Workspace } from './useBlockEditing.ts'

/**
 * The workspace switch of the template editor on narrow screens (out of `TemplateEditor`, #84):
 * the page, the tools, or the settings of the selected block, one at a time and full width. Wide
 * screens show all three side by side and hide the switch.
 */
defineProps<{
  modelValue: Workspace
  /** A block is selected: its settings can be shown. */
  hasSelection: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [workspace: Workspace]
}>()

const tabs: { workspace: Workspace; panel: string; label: string }[] = [
  { workspace: 'preview', panel: 'template-editor-preview', label: 'editor.preview' },
  { workspace: 'design', panel: 'template-editor-tools', label: 'editor.tools' },
  { workspace: 'settings', panel: 'template-editor-block-settings', label: 'editor.block' }
]
</script>

<style scoped>
.mobile-workspace-tabs {
  display: none;
}

@media (max-width: 900px) {
  .mobile-workspace-tabs {
    display: flex;
    flex: 0 0 auto;
    gap: 4px;
    padding: 5px 8px;
    border-bottom: 1px solid var(--color-border-strong);
    background: var(--color-surface-subtle);
  }

  .mobile-workspace-tabs button {
    flex: 1;
    min-width: 0;
    min-height: 40px;
    padding: 7px 10px;
    border: 1px solid transparent;
    border-radius: 6px;
    background: transparent;
    color: var(--color-text-strong);
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }

  .mobile-workspace-tabs button.active {
    border-color: var(--color-primary-border);
    background: var(--color-primary-soft);
    color: var(--color-primary-hover);
  }

  .mobile-workspace-tabs button:disabled {
    color: var(--color-text-subtle);
    cursor: not-allowed;
  }
}
</style>
