<template>
  <aside id="template-editor-tools" class="editor-sidebar" data-tour="editor-tools" role="tabpanel" :aria-label="$t('editor.tools')" tabindex="-1">
    <div class="sidebar-tabs" role="tablist">
      <button
        type="button"
        role="tab"
        class="sidebar-tab"
        :class="{ active: tab === 'design' }"
        :aria-selected="tab === 'design'"
        @click="emit('update:tab', 'design')"
      >{{ $t('editor.design') }}</button>
      <button
        type="button"
        role="tab"
        class="sidebar-tab"
        :class="{ active: tab === 'blocks' }"
        :aria-selected="tab === 'blocks'"
        @click="emit('update:tab', 'blocks')"
      >{{ $t('editor.blocks') }}</button>
    </div>
    <div class="sidebar-content">
      <template v-if="tab === 'design'">
        <DesignPanel
          :blocks="blocks"
          :margins="margins"
          @update:blocks="emit('update:blocks', $event)"
          @update:margins="emit('update:margins', $event)"
          @notify="emit('notify', $event)"
        />
        <details class="css-section">
          <summary>{{ $t('editor.cssTitle') }}</summary>
          <p class="css-hint">{{ $t('editor.cssHint') }}</p>
          <textarea
            :value="css"
            class="css-input"
            rows="6"
            spellcheck="false"
            :aria-label="$t('editor.css')"
            @input="emit('update:css', inputValue($event))"
          ></textarea>
        </details>
      </template>
      <template v-else>
        <BlockOutline
          :blocks="blocks"
          :selected-id="selectedBlockId"
          :issues="issues"
          @select="emit('select', $event)"
          @move="(from: number, to: number) => emit('move', from, to)"
          @remove="emit('remove', $event)"
          @add="(type: string, index: number) => emit('add', type, index)"
        />
        <BlockLibrary :available-blocks="BLOCK_TYPES" :blocks="blocks" @add-block="emit('addBlock', $event)" />
      </template>
    </div>
  </aside>
</template>

<script setup lang="ts">
import DesignPanel from './DesignPanel.vue'
import BlockOutline from './BlockOutline.vue'
import BlockLibrary from './BlockLibrary.vue'
import type { CanvasIssue } from './IssuesBar.vue'
import type { Margins, Notify } from './useBlockEditing.ts'
import { inputValue } from '../../utils/dom.ts'
import { BLOCK_TYPES, type Block } from '../../utils/template/blockRegistry.ts'

/**
 * The tools beside the template editor's page (out of `TemplateEditor`, #84): "Design" for the
 * simple settings (logo, colors, font, margins) and the template's own CSS, "Blöcke" for the
 * order of the blocks and the library to add more. On wide screens it opens with the tools
 * switch; on narrow ones it is a workspace of its own.
 */
defineProps<{
  tab: 'design' | 'blocks'
  blocks: Block[]
  margins: Margins
  /** The template's own CSS. */
  css: string
  selectedBlockId: string | null
  issues: CanvasIssue[]
}>()

const emit = defineEmits<{
  'update:tab': [tab: 'design' | 'blocks']
  'update:blocks': [blocks: Block[]]
  'update:margins': [patch: Partial<Margins>]
  'update:css': [css: string]
  notify: [toast: Parameters<Notify>[0]]
  select: [id: string]
  move: [from: number, to: number]
  remove: [id: string]
  /** A block type at a position (dropped on the outline). */
  add: [type: string, index: number]
  /** A block type from the library, added at the end. */
  addBlock: [blockType: { type: string }]
}>()
</script>

<style scoped>
.sidebar-tabs {
  display: flex;
  padding: 8px 8px 0;
  gap: 4px;
  border-bottom: 1px solid var(--color-border);
}

.sidebar-tab {
  flex: 1;
  padding: 8px;
  border: none;
  border-bottom: 2px solid transparent;
  background: none;
  font-size: 13px;
  font-weight: 500;
  color: var(--color-text-muted);
  cursor: pointer;
}

.sidebar-tab.active {
  color: var(--color-primary-hover);
  border-bottom-color: var(--color-primary);
  font-weight: 600;
}

.sidebar-content {
  flex: 1;
  overflow-y: auto;
}

.css-section {
  margin: 0 14px 16px;
  font-size: 12px;
  color: var(--color-text-strong);
}

.css-section summary {
  cursor: pointer;
}

.css-hint {
  margin: 6px 0;
  color: var(--color-text-muted);
  font-size: 11px;
}

.css-input {
  width: 100%;
  box-sizing: border-box;
  font-family: monospace;
  font-size: 12px;
  padding: 8px;
  border: 1px solid var(--color-border-strong);
  border-radius: 6px;
}
</style>
