<template>
  <div class="template-editor" @keydown="onKeydown">
    <!-- Top bar: what the template is, history, save -->
    <header class="editor-header">
      <div class="header-fields">
        <input
          v-model="form.name"
          class="name-input"
          type="text"
          :placeholder="$t('editor.name')"
          :aria-label="$t('editor.name')"
          maxlength="120"
        />
        <select
          v-if="!isDocumentContext"
          class="type-select"
          :value="form.documentTypeId"
          :aria-label="$t('editor.documentType')"
          @change="changeDocumentType(Number(inputValue($event)))"
        >
          <option v-for="dt in documentTypeOptions" :key="dt.id" :value="dt.id">{{ dt.label }}</option>
        </select>
        <label v-if="!isDocumentContext" class="default-check">
          <input v-model="form.isDefault" type="checkbox" />
          {{ $t('editor.defaultFor', { type: documentTypeLabel }) }}
        </label>
        <span v-else class="doc-specific-badge" :title="$t('editor.onlyOneHint')">{{ $t('editor.onlyOne') }}</span>
      </div>

      <div class="header-actions" data-tour="editor-actions">
        <button type="button" class="btn-icon" :disabled="!history.canUndo.value" :title="$t('editor.undoHint')" :aria-label="$t('editor.undo')" @click="undo">↶</button>
        <button type="button" class="btn-icon" :disabled="!history.canRedo.value" :title="$t('editor.redoHint')" :aria-label="$t('editor.redo')" @click="redo">↷</button>
        <span class="header-divider"></span>
        <button type="button" class="btn btn-outline" :disabled="pdfLoading || validation.errors.length > 0" :title="$t('editor.pdfHint')" @click="openPdfPreview">
          {{ pdfLoading ? $t('editor.pdfCreating') : $t('editor.pdfPreview') }}
        </button>
        <button type="button" class="btn btn-secondary" data-tour="editor-cancel" @click="handleCancelRequest">{{ $t('common.cancel') }}</button>
        <button type="button" class="btn btn-primary" :disabled="!canSave" :title="saveHint" @click="saveTemplate">{{ $t('common.save') }}</button>
      </div>
    </header>

    <div class="mobile-workspace-tabs" data-tour="editor-workspace-tabs" role="tablist" :aria-label="$t('editor.workspace')">
      <button
        type="button"
        role="tab"
        aria-controls="template-editor-preview"
        :aria-selected="mobileWorkspace === 'preview'"
        :class="{ active: mobileWorkspace === 'preview' }"
        @click="setMobileWorkspace('preview')"
      >{{ $t('editor.preview') }}</button>
      <button
        type="button"
        role="tab"
        aria-controls="template-editor-tools"
        :aria-selected="mobileWorkspace === 'design'"
        :class="{ active: mobileWorkspace === 'design' }"
        @click="setMobileWorkspace('design')"
      >{{ $t('editor.tools') }}</button>
      <button
        type="button"
        role="tab"
        aria-controls="template-editor-block-settings"
        :aria-selected="mobileWorkspace === 'settings'"
        :class="{ active: mobileWorkspace === 'settings' }"
        :disabled="!selectedBlock"
        @click="setMobileWorkspace('settings')"
      >{{ $t('editor.block') }}</button>
    </div>

    <div
      class="editor-body"
      :class="{
        'tools-open': toolsOpen,
        'mobile-preview': mobileWorkspace === 'preview',
        'mobile-design': mobileWorkspace === 'design',
        'mobile-settings': mobileWorkspace === 'settings'
      }"
    >
      <!-- Left: simple design controls or the block structure -->
      <aside id="template-editor-tools" class="editor-sidebar" data-tour="editor-tools" role="tabpanel" :aria-label="$t('editor.tools')" tabindex="-1">
        <div class="sidebar-tabs" role="tablist">
          <button
            type="button"
            role="tab"
            class="sidebar-tab"
            :class="{ active: sidebarTab === 'design' }"
            :aria-selected="sidebarTab === 'design'"
            @click="sidebarTab = 'design'"
          >{{ $t('editor.design') }}</button>
          <button
            type="button"
            role="tab"
            class="sidebar-tab"
            :class="{ active: sidebarTab === 'blocks' }"
            :aria-selected="sidebarTab === 'blocks'"
            @click="sidebarTab = 'blocks'"
          >{{ $t('editor.blocks') }}</button>
        </div>
        <div class="sidebar-content">
          <template v-if="sidebarTab === 'design'">
            <DesignPanel
              :blocks="form.blocks"
              :margins="margins"
              @update:blocks="setBlocks"
              @update:margins="updateMargins"
              @notify="notify"
            />
            <details class="css-section">
              <summary>{{ $t('editor.cssTitle') }}</summary>
              <p class="css-hint">{{ $t('editor.cssHint') }}</p>
              <textarea v-model="form.globalCss" class="css-input" rows="6" spellcheck="false" :aria-label="$t('editor.css')"></textarea>
            </details>
          </template>
          <template v-else>
            <BlockOutline
              :blocks="form.blocks"
              :selected-id="selectedBlockId"
              :issues="allIssues"
              @select="selectBlockById"
              @move="moveBlockTo"
              @remove="removeBlock"
              @add="addBlockAt"
            />
            <BlockLibrary :available-blocks="availableBlocks" :blocks="form.blocks" @add-block="addBlock" />
          </template>
        </div>
      </aside>

      <!-- Center: the page -->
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

      <!-- Right: settings of the selected block -->
      <BlockConfigPanel
        v-if="selectedBlock"
        id="template-editor-block-settings"
        role="tabpanel"
        :block="selectedBlock"
        :block-type="getBlockType(selectedBlock.type)"
        :preview-values="previewContext.variables"
        :issues="selectedIssues"
        @update="updateBlock"
        @close="deselectBlock"
        @duplicate="duplicateSelected"
        @remove="removeBlock(selectedBlock.id)"
        @notify="notify"
      />
    </div>

    <!-- Exact PDF preview -->
    <PdfPreviewDialog v-if="pdfUrl" :url="pdfUrl" :sample="pdfIsSample" @close="closePdfPreview" />

    <UnsavedChangesDialog v-if="guard.showConfirm.value" :can-save="canSave" @resolve="guard.resolve" />
  </div>
</template>

<script>
import { inputValue } from '../../utils/dom.ts'
import { markRaw } from 'vue'
import BlockLibrary from './BlockLibrary.vue'
import BlockConfigPanel from './BlockConfigPanel.vue'
import BlockOutline from './BlockOutline.vue'
import DesignPanel from './DesignPanel.vue'
import PdfPreviewDialog from './PdfPreviewDialog.vue'
import UnsavedChangesDialog from './UnsavedChangesDialog.vue'
import TemplateCanvas from './TemplateCanvas.vue'
import { showToast } from '../../composables/useToast.ts'
import ownerService from '../../services/api/ownerService.js'
import templateAPI from '../../services/api/templateService.js'
import { BLOCK_TYPES, getBlockByType, blockDisplayName, documentTitle } from '../../utils/template/blockRegistry.ts'
import {
  createBlock, createDefaultBlocks, normalizeBlocks, serializeBlocks, moveBlock, duplicateBlock, clone,
  layoutRows, composePageHtml
} from '../../utils/template/blockModel.ts'
import { validateBlocks, canAddBlock } from '../../utils/template/blockValidation.ts'
import { buildPreviewContext } from '../../utils/template/previewData.ts'
import { renderBlockPreview } from '../../utils/template/renderBlockPreview.js'
import { scopeCss, styleElement } from '../../utils/template/scopeCss.js'
import { TEMPLATE_BASE_CSS } from '../../utils/template/templateBaseCss.js'
import { escapeBlockData } from '../../utils/sanitize.ts'
import { INVOICE, DOCUMENT_TYPES, CREDIT_NOTE } from '../../data/documentTypes.ts'
import { useUnsavedChangesGuard } from '../../composables/useUnsavedChangesGuard.ts'
import { useHistory } from '../../composables/useHistory.ts'

/** Selector the preview CSS is confined to (see scopeCss). */
const PREVIEW_SCOPE = '.template-editor .invoice-box'

/**
 * Block-based template editor.
 *
 * Layout: the page preview is the primary workspace. On wide screens the
 * design / block tools are collapsed until requested; selecting a block
 * opens its settings beside the preview. On narrow screens the preview,
 * tools, and selected-block settings use separate full-width workspaces.
 *
 * State model: `form.blocks` is an array whose order is the block order
 * (`order` is written only on save). The selected block is referenced by id
 * and derived from `form.blocks`, so there is never a stale copy. Every change
 * goes through `form`, which feeds the undo history and the unsaved-changes
 * guard.
 *
 * Preview: blocks are rendered with the registry's `render()` from a preview
 * context (sample document → company data → the real document when
 * `liveData` is given). The saved `blocks` are never mutated with preview
 * data. "PDF-Vorschau" renders the unsaved draft on the server through the
 * real PDF pipeline.
 *
 * Props: `template` (to edit, or a preset for a new one), `liveData` (real
 * document data for per-document overrides: `variables`, `items`, `totals`,
 * `invoiceId`). Emits `save(templateData)` and `cancel`; exposes
 * `requestClose()` for parents' backdrop / close handlers.
 */
export default {
  name: 'TemplateEditor',
  components: { BlockLibrary, BlockConfigPanel, BlockOutline, DesignPanel, PdfPreviewDialog, UnsavedChangesDialog, TemplateCanvas },
  props: {
    template: { type: Object, default: () => null },
    liveData: { type: Object, default: null }
  },
  emits: ['save', 'cancel'],
  data() {
    return {
      form: {
        name: '',
        documentTypeId: INVOICE,
        isDefault: false,
        documentSpecific: false,
        marginTopMm: 15,
        marginBottomMm: 15,
        marginLeftMm: 15,
        marginRightMm: 15,
        globalCss: '',
        blocks: []
      },
      selectedBlockId: null,
      sidebarTab: 'design',
      toolsOpen: false,
      mobileWorkspace: 'preview',
      previewMode: /** @type {'live' | 'sample'} */ ('live'),
      owner: null,
      pdfUrl: null,
      pdfIsSample: true,
      pdfLoading: false,
      guard: null,
      history: null
    }
  },

  computed: {
    isEditing() {
      return !!(this.template && this.template.id)
    },
    /**
     * Editing the layout of one document (per-document override): document
     * type and "default" flag do not apply; the server forces them on save.
     */
    isDocumentContext() {
      return this.form.documentSpecific || !!this.liveData
    },
    availableBlocks() {
      return BLOCK_TYPES
    },
    documentTypeOptions() {
      // A credit note renders with the template of the invoice it cancels.
      return DOCUMENT_TYPES.filter(dt => dt.id !== CREDIT_NOTE)
    },
    documentTypeLabel() {
      // the interface name; the printed title (`documentTitle`) stays German
      const type = DOCUMENT_TYPES.find(dt => dt.id === this.form.documentTypeId)
      return type ? type.label : ''
    },
    margins() {
      const { marginTopMm, marginRightMm, marginBottomMm, marginLeftMm } = this.form
      return { marginTopMm, marginRightMm, marginBottomMm, marginLeftMm }
    },
    selectedBlock() {
      return this.form.blocks.find(b => b.id === this.selectedBlockId) || null
    },
    validation() {
      return validateBlocks(this.form.blocks)
    },
    allIssues() {
      return [
        ...this.validation.errors.map(i => ({ ...i, level: /** @type {'error'} */ ('error') })),
        ...this.validation.warnings.map(i => ({ ...i, level: /** @type {'warning'} */ ('warning') }))
      ]
    },
    issueBlockIds() {
      return new Set(this.allIssues.map(i => i.blockId).filter(Boolean))
    },
    selectedIssues() {
      return this.allIssues.filter(i => i.blockId === this.selectedBlockId)
    },
    canSave() {
      return !!this.form.name.trim() && this.form.blocks.length > 0 && this.validation.errors.length === 0
    },
    saveHint() {
      if (!this.form.name.trim()) return this.$t('editor.nameMissing')
      if (this.validation.errors.length) return this.validation.errors[0].message
      return this.$t('editor.saveHint')
    },
    previewContext() {
      return buildPreviewContext({
        owner: this.owner,
        liveData: this.liveData && this.previewMode === 'live' ? this.liveData : null,
        documentTypeId: this.form.documentTypeId
      })
    },
    renderedBlocks() {
      return this.form.blocks.map(block => ({
        block,
        name: blockDisplayName(block),
        html: this.renderBlock(block)
      }))
    },
    /** Page rows: two consecutive half-width blocks share a row, like in the PDF. */
    previewRows() {
      const rendered = this.renderedBlocks
      return layoutRows(this.form.blocks).map(row => ({
        half: row.half,
        items: row.items.map(({ index }) => ({ item: rendered[index], index }))
      }))
    },
    previewStyleTag() {
      const css = scopeCss(TEMPLATE_BASE_CSS + '\n' + (this.form.globalCss || ''), PREVIEW_SCOPE)
      return styleElement(css)
    },
    previewMarginStyle() {
      const m = this.form
      return { padding: `${m.marginTopMm}mm ${m.marginRightMm}mm ${m.marginBottomMm}mm ${m.marginLeftMm}mm` }
    }
  },

  watch: {
    form: {
      deep: true,
      handler() {
        this.history.record(this.form)
      }
    }
  },

  created() {
    this.guard = markRaw(useUnsavedChangesGuard(() => this.form))
    this.history = markRaw(useHistory())
    this.loadTemplate()
  },

  async mounted() {
    window.addEventListener('keydown', this.onWindowKeydown)
    await this.loadOwner()
  },

  beforeUnmount() {
    window.removeEventListener('keydown', this.onWindowKeydown)
    this.closePdfPreview()
  },

  methods: {
    inputValue,
    /** Initialises `form` from the `template` prop (or a default template). */
    loadTemplate() {
      const t = this.template
      if (t) {
        // `??` keeps a stored 0 mm margin (`||` turned it into the default).
        this.form = {
          name: t.name || '',
          documentTypeId: t.documentTypeId || INVOICE,
          isDefault: !!t.isDefault,
          documentSpecific: !!t.documentSpecific,
          marginTopMm: t.marginTopMm ?? 15,
          marginBottomMm: t.marginBottomMm ?? 15,
          marginLeftMm: t.marginLeftMm ?? 15,
          marginRightMm: t.marginRightMm ?? 15,
          globalCss: t.cssContent || '',
          blocks: normalizeBlocks(t.blocks)
        }
      }
      if (this.form.blocks.length === 0) {
        this.form.blocks = createDefaultBlocks()
        const meta = this.form.blocks.find(b => b.type === 'invoice-meta')
        if (meta) meta.data.invoiceTitle = documentTitle(this.form.documentTypeId)
      }
      if (!t || !t.id) this.sidebarTab = 'design'
      this.guard.snapshot()
      this.history.reset(this.form)
    },

    /** Loads the company data for the preview; without it the sample company is shown. */
    async loadOwner() {
      try {
        const response = await ownerService.getPrimaryOwner()
        const owner = response && response.data
        this.owner = owner && Object.keys(owner).length ? owner : null
      } catch {
        this.owner = null
      }
    },

    getBlockType(type) {
      return getBlockByType(type)
    },

    /**
     * Preview HTML of one block: variables resolved with the preview values,
     * then HTML-escaped, then rendered with document data from the context.
     * @param {Object} block
     * @returns {string}
     */
    renderBlock(block) {
      return renderBlockPreview(block, this.previewContext)
    },

    // --- block operations -------------------------------------------------

    setBlocks(blocks) {
      this.form.blocks = blocks
      if (this.selectedBlockId && !blocks.some(b => b.id === this.selectedBlockId)) {
        this.selectedBlockId = null
        if (this.mobileWorkspace === 'settings') this.mobileWorkspace = 'preview'
      }
    },

    updateBlock(updated) {
      const index = this.form.blocks.findIndex(b => b.id === updated.id)
      if (index !== -1) this.form.blocks.splice(index, 1, updated)
    },

    selectBlockById(id) {
      this.selectedBlockId = id
      if (this.sidebarTab === 'design') this.sidebarTab = 'blocks'
      this.toolsOpen = false
      this.mobileWorkspace = 'settings'
    },

    deselectBlock() {
      this.selectedBlockId = null
      if (this.mobileWorkspace === 'settings') this.mobileWorkspace = 'preview'
    },

    /** Selects one full-width workspace on narrow screens and refits the page when shown. */
    setMobileWorkspace(workspace) {
      if (workspace === 'settings' && !this.selectedBlock) return
      this.mobileWorkspace = workspace
      if (workspace === 'preview') {
        this.$nextTick(() => /** @type {{ fitZoom: () => void } | undefined} */ (this.$refs.canvas)?.fitZoom())
      }
    },

    /**
     * Adds a block of a type at the end (or at `index`), if its limit allows.
     * @param {Object} blockType - Registry entry
     */
    addBlock(blockType) {
      this.addBlockAt(blockType.type, this.form.blocks.length)
    },

    addBlockAt(type, index) {
      if (!canAddBlock(this.form.blocks, type)) {
        this.notify({ type: 'warning', message: this.$t('editor.alreadyThere', { name: getBlockByType(type)?.name || type }) })
        return
      }
      const block = createBlock(type)
      if (!block) return
      if (type === 'invoice-meta') block.data.invoiceTitle = documentTitle(this.form.documentTypeId)
      if (type === 'address' && this.form.blocks.some(b => b.type === 'address' && (b.data.role || 'sender') === 'sender')) {
        Object.assign(block, createBlock('address', { role: 'receiver' }), { id: block.id })
      }
      const at = Math.max(0, Math.min(this.form.blocks.length, index))
      this.form.blocks.splice(at, 0, block)
      this.selectBlockById(block.id)
    },

    moveBlockTo(from, to) {
      moveBlock(this.form.blocks, from, to)
    },

    removeBlock(id) {
      const index = this.form.blocks.findIndex(b => b.id === id)
      if (index === -1) return
      const [removed] = this.form.blocks.splice(index, 1)
      if (this.selectedBlockId === id) {
        this.selectedBlockId = null
        if (this.mobileWorkspace === 'settings') this.mobileWorkspace = 'preview'
      }
      this.notify({ type: 'info', message: this.$t('editor.removed', { name: blockDisplayName(removed) }) })
    },

    duplicateSelected() {
      const block = this.selectedBlock
      if (!block) return
      if (!canAddBlock(this.form.blocks, block.type)) {
        this.notify({ type: 'warning', message: this.$t('editor.issues.once', { name: blockDisplayName(block) }) })
        return
      }
      const copy = duplicateBlock(block)
      const index = this.form.blocks.findIndex(b => b.id === block.id)
      this.form.blocks.splice(index + 1, 0, copy)
      this.selectedBlockId = copy.id
    },

    updateMargins(patch) {
      Object.assign(this.form, patch)
    },

    /** Changes the document type; the title follows when it was the old type's name. */
    changeDocumentType(typeId) {
      const meta = this.form.blocks.find(b => b.type === 'invoice-meta')
      if (meta && (meta.data.invoiceTitle || '') === documentTitle(this.form.documentTypeId)) {
        meta.data.invoiceTitle = documentTitle(typeId)
      }
      this.form.documentTypeId = typeId
    },

    // --- history ------------------------------------------------------------

    applyHistoryState(state) {
      this.form = state
      if (this.selectedBlockId && !state.blocks.some(b => b.id === this.selectedBlockId)) {
        this.selectedBlockId = null
        if (this.mobileWorkspace === 'settings') this.mobileWorkspace = 'preview'
      }
    },
    undo() {
      this.history.undo(this.applyHistoryState)
    },
    redo() {
      this.history.redo(this.applyHistoryState)
    },

    // --- keyboard -----------------------------------------------------------

    /** Whether the event comes from a text field (which handles its own keys). */
    isTyping(event) {
      const el = event.target
      return !!el && (el.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName))
    },

    onKeydown(event) {
      if (this.guard.showConfirm.value || this.pdfUrl) return
      const mod = event.ctrlKey || event.metaKey
      if (mod && event.key.toLowerCase() === 's') {
        event.preventDefault()
        this.saveTemplate()
        return
      }
      if (this.isTyping(event)) return
      if (mod && event.key.toLowerCase() === 'z') {
        event.preventDefault()
        event.shiftKey ? this.redo() : this.undo()
      } else if (mod && event.key.toLowerCase() === 'y') {
        event.preventDefault()
        this.redo()
      } else if (mod && event.key.toLowerCase() === 'd' && this.selectedBlock) {
        event.preventDefault()
        this.duplicateSelected()
      } else if ((event.key === 'Delete' || event.key === 'Backspace') && this.selectedBlock && !event.target.closest('.block-outline')) {
        event.preventDefault()
        this.removeBlock(this.selectedBlock.id)
      } else if (event.altKey && (event.key === 'ArrowUp' || event.key === 'ArrowDown') && this.selectedBlock && !event.target.closest('.block-outline')) {
        event.preventDefault()
        const index = this.form.blocks.findIndex(b => b.id === this.selectedBlockId)
        this.moveBlockTo(index, index + (event.key === 'ArrowUp' ? -1 : 1))
      }
    },

    /** Esc closes the PDF preview, then deselects (dialogs handle Esc themselves). */
    onWindowKeydown(event) {
      if (event.key !== 'Escape' || this.guard.showConfirm.value) return
      if (this.pdfUrl) {
        this.closePdfPreview()
      } else if (this.selectedBlockId && !(event.target && event.target.closest && event.target.closest('.variable-picker'))) {
        this.deselectBlock()
      }
    },

    // --- notifications ----------------------------------------------------------

    /**
     * Shows a short message through the app's toasts (`showToast`); a warning shows as a notice.
     * @param {{type?: string, message: string}} toast
     */
    notify({ type = 'info', message }) {
      showToast(message, { kind: type === 'error' ? 'error' : 'info' })
    },

    // --- PDF preview -----------------------------------------------------------

    async openPdfPreview() {
      this.pdfLoading = true
      const useLive = !!(this.liveData && this.previewMode === 'live' && this.liveData.invoiceId)
      try {
        const response = await templateAPI.previewPdf(this.buildPayload(), useLive ? this.liveData.invoiceId : null)
        this.closePdfPreview()
        this.pdfIsSample = !useLive
        this.pdfUrl = URL.createObjectURL(new Blob([response.data], { type: 'application/pdf' }))
      } catch (error) {
        let message = error.message
        const data = error.response && error.response.data
        if (data instanceof Blob) {
          try { message = JSON.parse(await data.text()).message || message } catch { /* keep message */ }
        } else if (data && data.message) {
          message = data.message
        }
        this.notify({ type: 'error', message: this.$t('editor.pdfFailed', { reason: message }) })
      } finally {
        this.pdfLoading = false
      }
    },

    closePdfPreview() {
      if (this.pdfUrl) URL.revokeObjectURL(this.pdfUrl)
      this.pdfUrl = null
    },

    // --- save / close ----------------------------------------------------------

    /**
     * HTML of the template with placeholders kept, stored in the legacy column
     * `htmlContent`. Nothing reads it: the PDF renders the blocks, and the
     * DOCX/ODT exchange (utils/documents/documentExchange.ts) works from the blocks too.
     * @returns {string}
     */
    generateRenderedHtml() {
      const css = TEMPLATE_BASE_CSS + (this.form.globalCss || '')
      const m = this.form
      const ctx = { variables: {}, items: [], totals: null, documentTypeId: m.documentTypeId }
      const body = composePageHtml(this.form.blocks, block => {
        const type = getBlockByType(block.type)
        return type ? type.render(escapeBlockData(block.data || {}), block.config || {}, ctx) : ''
      })
      return `<style>${css.replace(/<\/style/gi, '<\\/style')}</style><div class="invoice-box" style="padding: ${m.marginTopMm}mm ${m.marginRightMm}mm ${m.marginBottomMm}mm ${m.marginLeftMm}mm;">${body}</div>`
    },

    /** The `InvoiceTemplateDto` sent to the server. */
    buildPayload() {
      const { globalCss, blocks, ...rest } = clone(this.form)
      return {
        ...rest,
        cssContent: globalCss || '',
        htmlContent: this.generateRenderedHtml(),
        blocks: JSON.stringify(serializeBlocks(blocks))
      }
    },

    saveTemplate() {
      if (!this.canSave) {
        this.notify({ type: 'warning', message: this.saveHint })
        return
      }
      this.$emit('save', this.buildPayload())
    },

    async handleCancelRequest() {
      const action = await this.guard.requestClose()
      if (action === 'save') {
        this.saveTemplate()
      } else if (action === 'discard') {
        this.guard.markSaved()
        this.$emit('cancel')
      }
      return action
    },

    requestClose() {
      return this.handleCancelRequest()
    }
  }
}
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

/* top bar */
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

.editor-header .btn {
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

.mobile-workspace-tabs {
  display: none;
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
