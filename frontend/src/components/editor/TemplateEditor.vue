<template>
  <div class="template-editor" @keydown="onKeydown">
    <EditorHeader
      v-model:name="form.name"
      v-model:is-default="form.isDefault"
      :document-type-id="form.documentTypeId"
      :document-context="isDocumentContext"
      :can-undo="history.canUndo.value"
      :can-redo="history.canRedo.value"
      :pdf-loading="pdfLoading"
      :has-errors="validation.errors.length > 0"
      :can-save="canSave"
      :save-hint="saveHint"
      @change-type="changeDocumentType"
      @undo="undo"
      @redo="redo"
      @pdf="openPdf"
      @cancel="handleCancelRequest"
      @save="saveTemplate"
    />

    <WorkspaceTabs :model-value="mobileWorkspace" :has-selection="!!selectedBlock" @update:model-value="setMobileWorkspace" />

    <div
      class="editor-body"
      :class="{
        'tools-open': toolsOpen,
        'mobile-preview': mobileWorkspace === 'preview',
        'mobile-design': mobileWorkspace === 'design',
        'mobile-settings': mobileWorkspace === 'settings'
      }"
    >
      <EditorSidebar
        v-model:tab="sidebarTab"
        v-model:css="form.globalCss"
        :blocks="form.blocks"
        :margins="margins"
        :selected-block-id="selectedBlockId"
        :issues="allIssues"
        @update:blocks="setBlocks"
        @update:margins="updateMargins"
        @notify="notify"
        @select="selectBlockById"
        @move="moveBlockTo"
        @remove="removeBlock"
        @add="addBlockAt"
        @add-block="addBlock"
      />

      <TemplateCanvas
        ref="canvas"
        v-model:tools-open="toolsOpen"
        v-model:preview-mode="previewMode"
        :rows="previewRows"
        :style-tag="previewStyleTag"
        :margin-style="previewMarginStyle"
        :selected-block-id="selectedBlockId"
        :issue-block-ids="issueBlockIds"
        :issues="allIssues"
        :block-count="form.blocks.length"
        :has-live-data="!!liveData"
        :has-owner="!!owner"
        @select="selectBlockById"
        @deselect="deselectBlock"
        @move="moveBlockTo"
        @duplicate="duplicateSelected"
        @remove="removeBlock"
        @add="addBlockAt"
      />

      <BlockConfigPanel
        v-if="selectedBlock"
        id="template-editor-block-settings"
        role="tabpanel"
        :block="selectedBlock"
        :block-type="getBlockByType(selectedBlock.type)"
        :preview-values="previewContext.variables"
        :issues="selectedIssues"
        @update="updateBlock"
        @close="deselectBlock"
        @duplicate="duplicateSelected"
        @remove="removeBlock(selectedBlock.id)"
        @notify="notify"
      />
    </div>

    <PdfPreviewDialog v-if="pdfUrl" :url="pdfUrl" :sample="pdfIsSample" @close="closePdfPreview" />

    <UnsavedChangesDialog v-if="guard.showConfirm.value" :can-save="canSave" @resolve="guard.resolve" />
  </div>
</template>

<script setup lang="ts">
import { computed, markRaw, nextTick, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import BlockConfigPanel from './BlockConfigPanel.vue'
import EditorHeader from './EditorHeader.vue'
import EditorSidebar from './EditorSidebar.vue'
import PdfPreviewDialog from './PdfPreviewDialog.vue'
import TemplateCanvas from './TemplateCanvas.vue'
import UnsavedChangesDialog from './UnsavedChangesDialog.vue'
import WorkspaceTabs from './WorkspaceTabs.vue'
import { useBlockEditing, type Notify, type Workspace } from './useBlockEditing.ts'
import { useEditorShortcuts } from './useEditorShortcuts.ts'
import { usePdfPreview } from './usePdfPreview.ts'
import { useTemplatePreview } from './useTemplatePreview.ts'
import { showToast } from '../../composables/useToast.ts'
import { useHistory } from '../../composables/useHistory.ts'
import { useUnsavedChangesGuard, type CloseAction } from '../../composables/useUnsavedChangesGuard.ts'
import ownerService from '../../services/api/ownerService.js'
import { getBlockByType } from '../../utils/template/blockRegistry.ts'
import { validateBlocks } from '../../utils/template/blockValidation.ts'
import type { LiveData } from '../../utils/template/previewData.ts'
import {
  formFromTemplate, templatePayload, type TemplateForm, type TemplatePayload, type TemplateSource
} from '../../utils/template/templateForm.ts'
import type { Owner } from '../../api/types.js'

/**
 * Block-based template editor.
 *
 * Layout: the page (`TemplateCanvas`) is the primary workspace. On wide screens the tools
 * (`EditorSidebar`) are collapsed until requested; selecting a block opens its settings
 * (`BlockConfigPanel`) beside the page. On narrow screens page, tools and settings are full-width
 * workspaces (`WorkspaceTabs`).
 *
 * State: `form` (`templateForm.ts`) holds the template; `blocks` is an array whose order is the
 * block order. Every change goes through `form`, which feeds the undo history and the
 * unsaved-changes guard. Selection and block operations: `useBlockEditing`; keys:
 * `useEditorShortcuts`; the page: `useTemplatePreview`; "PDF-Vorschau" renders the unsaved draft
 * on the server: `usePdfPreview`.
 *
 * Emits `save(templateData)` and `cancel`; exposes `requestClose()` for the parents' backdrop and
 * close handlers.
 */
const props = withDefaults(defineProps<{
  /** The template to edit, or a preset for a new one. */
  template?: TemplateSource | null
  /** Real document data for the layout of one document (`variables`, `items`, `totals`, `invoiceId`). */
  liveData?: LiveData | null
}>(), { template: null, liveData: null })

const emit = defineEmits<{
  save: [templateData: TemplatePayload]
  cancel: []
}>()

const { t } = useI18n()

const form = ref<TemplateForm>(formFromTemplate(props.template))
const owner = ref<Owner | null>(null)
const previewMode = ref<'live' | 'sample'>('live')
const canvas = ref<{ fitZoom: () => void } | null>(null)
const guard = markRaw(useUnsavedChangesGuard(() => form.value))
const history = markRaw(useHistory())

/** Shows a short message through the app's toasts; a warning shows as a notice. */
const notify: Notify = ({ type = 'info', message }) => {
  showToast(message, { kind: type === 'error' ? 'error' : 'info' })
}

const {
  selectedBlockId, sidebarTab, toolsOpen, mobileWorkspace, selectedBlock,
  setBlocks, updateBlock, selectBlockById, deselectBlock, addBlock, addBlockAt, moveBlockTo,
  removeBlock, duplicateSelected, updateMargins, changeDocumentType, applyHistoryState
} = useBlockEditing(form, t, notify)

const { previewContext, previewRows, previewStyleTag, previewMarginStyle } =
  useTemplatePreview(form, owner, () => props.liveData, previewMode)

const { pdfUrl, pdfIsSample, pdfLoading, openPdfPreview, closePdfPreview } =
  usePdfPreview(reason => notify({ type: 'error', message: t('editor.pdfFailed', { reason }) }))

/** Editing the layout of one document: type and "default" do not apply; the server forces them. */
const isDocumentContext = computed(() => form.value.documentSpecific || !!props.liveData)

const margins = computed(() => {
  const { marginTopMm, marginRightMm, marginBottomMm, marginLeftMm } = form.value
  return { marginTopMm, marginRightMm, marginBottomMm, marginLeftMm }
})

const validation = computed(() => validateBlocks(form.value.blocks))

const allIssues = computed(() => [
  ...validation.value.errors.map(i => ({ ...i, level: 'error' as const })),
  ...validation.value.warnings.map(i => ({ ...i, level: 'warning' as const }))
])

const issueBlockIds = computed(() => new Set(allIssues.value.flatMap(i => (i.blockId ? [i.blockId] : []))))

const selectedIssues = computed(() => allIssues.value.filter(i => i.blockId === selectedBlockId.value))

const canSave = computed(() =>
  !!form.value.name.trim() && form.value.blocks.length > 0 && validation.value.errors.length === 0
)

const saveHint = computed(() => {
  if (!form.value.name.trim()) return t('editor.nameMissing')
  return validation.value.errors[0]?.message ?? t('editor.saveHint')
})

watch(form, () => history.record(form.value), { deep: true })

guard.snapshot()
history.reset(form.value)

/** Loads the company data for the preview; without it the sample company is shown. */
onMounted(async () => {
  try {
    const response = await ownerService.getPrimaryOwner()
    owner.value = response?.data && Object.keys(response.data).length ? response.data : null
  } catch {
    owner.value = null
  }
})

const undo = (): boolean => history.undo(applyHistoryState)
const redo = (): boolean => history.redo(applyHistoryState)

/** Selects one full-width workspace on narrow screens and refits the page when it is shown. */
function setMobileWorkspace(workspace: Workspace): void {
  if (workspace === 'settings' && !selectedBlock.value) return
  mobileWorkspace.value = workspace
  if (workspace === 'preview') void nextTick(() => canvas.value?.fitZoom())
}

function openPdf(): Promise<void> {
  const live = props.liveData && previewMode.value === 'live' ? props.liveData.invoiceId ?? null : null
  return openPdfPreview(templatePayload(form.value), live)
}

function saveTemplate(): void {
  if (!canSave.value) {
    notify({ type: 'warning', message: saveHint.value })
    return
  }
  emit('save', templatePayload(form.value))
}

/** Closing: asks first when something changed; "Speichern" saves, "Verwerfen" leaves. */
async function handleCancelRequest(): Promise<CloseAction> {
  const action = await guard.requestClose()
  if (action === 'save') {
    saveTemplate()
  } else if (action === 'discard') {
    guard.markSaved()
    emit('cancel')
  }
  return action
}

const { onKeydown } = useEditorShortcuts({
  dialogOpen: () => guard.showConfirm.value || !!pdfUrl.value,
  confirmOpen: () => guard.showConfirm.value,
  pdfOpen: () => !!pdfUrl.value,
  closePdf: closePdfPreview,
  selectedIndex: () => form.value.blocks.findIndex(b => b.id === selectedBlockId.value),
  save: saveTemplate,
  undo,
  redo,
  duplicate: duplicateSelected,
  remove: () => { if (selectedBlockId.value) removeBlock(selectedBlockId.value) },
  move: moveBlockTo,
  deselect: deselectBlock
})

defineExpose({ requestClose: handleCancelRequest })
</script>

<style scoped>
.template-editor {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--color-surface);
  border-radius: 8px;
  overflow: hidden;
  color: var(--color-text);
}

/* body */
.editor-body {
  flex: 1;
  display: flex;
  min-height: 0;
  overflow: hidden;
}

.editor-sidebar {
  display: none;
  width: clamp(240px, 20vw, 320px);
  flex-shrink: 0;
  flex-direction: column;
  border-right: 1px solid var(--color-border);
  background: var(--color-surface-subtle);
  min-height: 0;
}

.editor-body.tools-open .editor-sidebar {
  display: flex;
}

@media (max-width: 1100px) and (min-width: 901px) {
  .editor-body.tools-open .editor-sidebar {
    width: 230px;
  }

  .editor-body :deep(.block-config-panel) {
    width: 300px;
  }
}

/* Narrow screens use one full-width workspace at a time. */
@media (max-width: 900px) {
  .editor-body {
    flex-direction: column;
    overflow: hidden;
  }

  .editor-sidebar {
    width: 100%;
    flex: 1;
    min-height: 0;
    max-height: none;
    border-right: none;
    border-bottom: none;
  }

  .editor-body .preview-pane {
    display: none;
    flex: 1;
    min-height: 0;
  }

  .editor-body.mobile-preview .preview-pane,
  .editor-body.mobile-design .editor-sidebar {
    display: flex;
  }

  .editor-body.mobile-settings :deep(.block-config-panel) {
    display: flex;
    flex: 1;
    width: 100%;
    min-height: 0;
    max-height: none;
    border: 0;
  }

  .editor-body.mobile-preview .editor-sidebar,
  .editor-body.mobile-design .preview-pane,
  .editor-body.mobile-settings .editor-sidebar,
  .editor-body.mobile-settings .preview-pane,
  .editor-body:not(.mobile-settings) :deep(.block-config-panel) {
    display: none;
  }
}

</style>
