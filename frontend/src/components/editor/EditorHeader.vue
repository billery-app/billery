<template>
  <header class="editor-header">
    <div class="header-fields">
      <input
        :value="name"
        class="name-input"
        type="text"
        :placeholder="$t('editor.name')"
        :aria-label="$t('editor.name')"
        maxlength="120"
        @input="emit('update:name', inputValue($event))"
      />
      <template v-if="!documentContext">
        <select
          class="type-select"
          :value="documentTypeId"
          :aria-label="$t('editor.documentType')"
          @change="emit('changeType', Number(inputValue($event)))"
        >
          <option v-for="dt in documentTypeOptions" :key="dt.id" :value="dt.id">{{ dt.label }}</option>
        </select>
        <label class="default-check">
          <input type="checkbox" :checked="isDefault" @change="emit('update:isDefault', inputChecked($event))" />
          {{ $t('editor.defaultFor', { type: documentTypeLabel }) }}
        </label>
      </template>
      <span v-else class="doc-specific-badge" :title="$t('editor.onlyOneHint')">{{ $t('editor.onlyOne') }}</span>
    </div>

    <div class="header-actions" data-tour="editor-actions">
      <button type="button" class="btn-icon" :disabled="!canUndo" :title="$t('editor.undoHint')" :aria-label="$t('editor.undo')" @click="emit('undo')">↶</button>
      <button type="button" class="btn-icon" :disabled="!canRedo" :title="$t('editor.redoHint')" :aria-label="$t('editor.redo')" @click="emit('redo')">↷</button>
      <span class="header-divider"></span>
      <button type="button" class="btn btn-outline" :disabled="pdfLoading || hasErrors" :title="$t('editor.pdfHint')" @click="emit('pdf')">
        {{ pdfLoading ? $t('editor.pdfCreating') : $t('editor.pdfPreview') }}
      </button>
      <button type="button" class="btn btn-secondary" data-tour="editor-cancel" @click="emit('cancel')">{{ $t('common.cancel') }}</button>
      <button type="button" class="btn btn-primary" :disabled="!canSave" :title="saveHint" @click="emit('save')">{{ $t('common.save') }}</button>
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { inputChecked, inputValue } from '../../utils/dom.ts'
import { CREDIT_NOTE, DOCUMENT_TYPES } from '../../data/documentTypes.ts'

/**
 * The top bar of the template editor (out of `TemplateEditor`, #84): the template's name, its
 * document type and whether it is that type's default, then undo / redo, the exact PDF preview,
 * cancel and save. For the layout of one document the type and the default do not apply (the
 * server forces them); a badge says the template is for this document only.
 */
const props = defineProps<{
  name: string
  documentTypeId: number
  isDefault: boolean
  /** Editing the layout of one document. */
  documentContext: boolean
  canUndo: boolean
  canRedo: boolean
  pdfLoading: boolean
  /** The template has errors: no PDF preview. */
  hasErrors: boolean
  canSave: boolean
  /** Why saving is not possible, or what it does. */
  saveHint: string
}>()

const emit = defineEmits<{
  'update:name': [name: string]
  'update:isDefault': [isDefault: boolean]
  /** Another document type (the editor renames an untouched title). */
  changeType: [typeId: number]
  undo: []
  redo: []
  pdf: []
  cancel: []
  save: []
}>()

/** A credit note renders with the template of the invoice it cancels. */
const documentTypeOptions = DOCUMENT_TYPES.filter(dt => dt.id !== CREDIT_NOTE)

/** The interface name of the type; the printed title (`documentTitle`) stays German. */
const documentTypeLabel = computed(() => DOCUMENT_TYPES.find(dt => dt.id === props.documentTypeId)?.label ?? '')
</script>

<style scoped>
.editor-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 10px 16px;
  border-bottom: 1px solid var(--color-border);
  background: var(--color-surface);
}

.header-fields {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  min-width: 0;
  flex: 1;
}

.name-input {
  flex: 1 1 220px;
  max-width: 340px;
  padding: 7px 10px;
  border: 1px solid transparent;
  border-radius: 6px;
  font-size: 16px;
  font-weight: 600;
  color: var(--color-text);
  background: var(--color-surface-subtle);
}

.name-input:hover {
  border-color: var(--color-border);
}

.name-input:focus {
  outline: none;
  border-color: var(--color-primary);
  background: var(--color-surface);
  box-shadow: var(--shadow-focus);
}

.type-select {
  padding: 7px 10px;
  border: 1px solid var(--color-border-strong);
  border-radius: 6px;
  font-size: 13px;
  background: var(--color-surface);
}

.default-check {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--color-text-strong);
  white-space: nowrap;
}

.doc-specific-badge {
  padding: 4px 10px;
  border-radius: 12px;
  background: var(--color-warning-soft);
  color: var(--color-warning-text);
  font-size: 12px;
  font-weight: 600;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.header-divider {
  width: 1px;
  height: 24px;
  background: var(--color-border);
}

.btn {
  padding: 8px 16px;
  white-space: nowrap;
}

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

.btn-icon:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.btn-icon:hover:not(:disabled) {
  background: var(--color-surface-muted);
}

@media (max-width: 600px) {
  .editor-header {
    gap: 8px;
    padding: 8px;
  }

  .header-fields {
    gap: 6px;
  }

  .name-input {
    flex-basis: 100%;
    max-width: none;
    min-width: 0;
  }

  .type-select {
    flex: 1;
    min-width: 0;
  }

  .default-check {
    white-space: normal;
    font-size: 12px;
  }

  .header-actions {
    width: 100%;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 6px;
  }

  .header-divider {
    display: none;
  }

  .header-actions .btn-outline,
  .header-actions .btn-secondary,
  .header-actions .btn-primary {
    padding: 8px 10px;
    font-size: 12px;
  }
}
</style>
