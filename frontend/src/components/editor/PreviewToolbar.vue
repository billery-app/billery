<template>
  <div class="preview-toolbar">
    <div class="preview-context">
      <button
        type="button"
        class="toolbar-toggle"
        data-tour="editor-tools-toggle"
        :aria-expanded="toolsOpen"
        aria-controls="template-editor-tools"
        @click="emit('update:toolsOpen', !toolsOpen)"
      >{{ toolsOpen ? $t('editor.closeTools') : $t('editor.tools') }}</button>
      <div v-if="hasLiveData" class="segmented" role="radiogroup" :aria-label="$t('editor.previewData')">
        <button type="button" role="radio" :aria-checked="previewMode === 'live'" :class="{ active: previewMode === 'live' }" @click="emit('update:previewMode', 'live')">{{ $t('editor.thisDocument') }}</button>
        <button type="button" role="radio" :aria-checked="previewMode === 'sample'" :class="{ active: previewMode === 'sample' }" @click="emit('update:previewMode', 'sample')">{{ $t('editor.sampleData') }}</button>
      </div>
      <span v-else class="preview-label">{{ hasOwner ? $t('editor.previewWithOwner') : $t('editor.previewWithSample') }}</span>
    </div>
    <div class="zoom-controls">
      <button type="button" class="btn-icon" :title="$t('editor.zoomOut')" :aria-label="$t('editor.zoomOut')" @click="emit('zoom', -0.1)">−</button>
      <span class="zoom-level">{{ Math.round(zoom * 100) }}%</span>
      <button type="button" class="btn-icon" :title="$t('editor.zoomIn')" :aria-label="$t('editor.zoomIn')" @click="emit('zoom', 0.1)">+</button>
      <button type="button" class="btn-text" :title="$t('editor.fitHint')" @click="emit('fit')">{{ $t('editor.fit') }}</button>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * The toolbar above the template editor's page (out of `TemplateCanvas`, #84): the switch for the
 * design and block tools (wide screens), the choice between the real document and sample data
 * (per-document layout) or a note which data the preview shows, and the zoom.
 */
defineProps<{
  toolsOpen: boolean
  hasLiveData: boolean
  previewMode: 'live' | 'sample'
  hasOwner: boolean
  /** The zoom factor, 1 for 100 %. */
  zoom: number
}>()

const emit = defineEmits<{
  'update:toolsOpen': [open: boolean]
  'update:previewMode': [mode: 'live' | 'sample']
  /** Zoom in or out by this step. */
  zoom: [delta: number]
  /** Fit the page to the pane's width. */
  fit: []
}>()
</script>

<style scoped>
.btn-icon {
  width: 32px;
  height: 32px;
  border: 1px solid var(--color-border-strong);
  border-radius: 6px;
  background: var(--color-surface);
  cursor: pointer;
  font-size: 16px;
  color: var(--color-text-strong);
}

.btn-icon:hover:not(:disabled) {
  background: var(--color-surface-muted);
}

.btn-text {
  border: none;
  background: none;
  color: var(--color-primary);
  font-size: 12px;
  cursor: pointer;
  padding: 4px 6px;
}

.preview-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 14px;
  background: var(--color-surface);
  border-bottom: 1px solid var(--color-border);
}

.preview-context {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.toolbar-toggle {
  flex-shrink: 0;
  padding: 6px 10px;
  border: 1px solid var(--color-border-strong);
  border-radius: 6px;
  background: var(--color-surface);
  color: var(--color-text-strong);
  font-size: 12px;
  cursor: pointer;
}

.toolbar-toggle:hover {
  background: var(--color-surface-subtle);
}

.preview-label {
  font-size: 12px;
  color: var(--color-text-muted);
}

.segmented {
  display: inline-flex;
  border: 1px solid var(--color-border-strong);
  border-radius: 6px;
  overflow: hidden;
}

.segmented button {
  padding: 5px 12px;
  border: none;
  border-right: 1px solid var(--color-border-strong);
  background: var(--color-surface);
  font-size: 12px;
  cursor: pointer;
  color: var(--color-text-strong);
}

.segmented button:last-child {
  border-right: none;
}

.segmented button.active {
  background: var(--color-primary-soft);
  color: var(--color-primary-hover);
  font-weight: 600;
}

.zoom-controls {
  display: flex;
  align-items: center;
  gap: 6px;
}

.zoom-controls .btn-icon {
  width: 28px;
  height: 28px;
}

.zoom-level {
  min-width: 42px;
  text-align: center;
  font-size: 12px;
  color: var(--color-text-muted);
}

@media (max-width: 900px) {
  .preview-toolbar {
    flex-wrap: wrap;
    gap: 8px;
    padding: 7px 10px;
  }

  .preview-context {
    flex: 1 1 100%;
    justify-content: space-between;
  }

  .toolbar-toggle {
    display: none;
  }

  .preview-label {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .zoom-controls {
    width: 100%;
    justify-content: flex-end;
  }
}

@media (max-width: 600px) {
  .preview-toolbar {
    padding: 6px 8px;
  }

  .segmented button {
    padding: 6px 8px;
    font-size: 11px;
  }
}
</style>
