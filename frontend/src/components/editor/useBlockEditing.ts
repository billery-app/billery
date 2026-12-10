import { computed, ref, type Ref } from 'vue'
import type { Block } from '../../utils/template/blockRegistry.ts'
import { blockDisplayName, documentTitle, getBlockByType } from '../../utils/template/blockRegistry.ts'
import { createBlock, duplicateBlock, moveBlock } from '../../utils/template/blockModel.ts'
import { canAddBlock } from '../../utils/template/blockValidation.ts'
import type { TemplateForm } from '../../utils/template/templateForm.ts'

/** The full-width workspaces of narrow screens. */
export type Workspace = 'preview' | 'design' | 'settings'

/** The page margins in mm, as the design panel edits them. */
export type Margins = Pick<TemplateForm, 'marginTopMm' | 'marginRightMm' | 'marginBottomMm' | 'marginLeftMm'>

/** Shows a short message (the editor passes the app's toasts). */
export type Notify = (toast: { type?: 'info' | 'warning' | 'error'; message: string }) => void

/**
 * The template editor's work on its blocks (out of `TemplateEditor`, #84): which block is
 * selected, which tools and workspace are shown, and adding, moving, duplicating and removing
 * blocks. Every change goes through `form`, which feeds the undo history and the unsaved-changes
 * guard; the selected block is an id and derived from `form.blocks`, so there is never a stale copy.
 *
 * @param form the editor's form
 * @param t translates a message
 * @param notify shows a message (a block that may occur only once, a removed block)
 * @returns the selection state and the operations
 */
export function useBlockEditing(
  form: Ref<TemplateForm>,
  t: (key: string, values?: Record<string, unknown>) => string,
  notify: Notify
) {
  const selectedBlockId = ref<string | null>(null)
  const sidebarTab = ref<'design' | 'blocks'>('design')
  const toolsOpen = ref(false)
  const mobileWorkspace = ref<Workspace>('preview')

  const selectedBlock = computed(() => form.value.blocks.find(b => b.id === selectedBlockId.value) || null)

  /** Leaves the settings workspace when the selected block is gone. */
  function dropSelectionUnless(blocks: Block[]): void {
    if (selectedBlockId.value && !blocks.some(b => b.id === selectedBlockId.value)) {
      deselectBlock()
    }
  }

  function setBlocks(blocks: Block[]): void {
    form.value.blocks = blocks
    dropSelectionUnless(blocks)
  }

  function updateBlock(updated: Block): void {
    const index = form.value.blocks.findIndex(b => b.id === updated.id)
    if (index !== -1) form.value.blocks.splice(index, 1, updated)
  }

  function selectBlockById(id: string): void {
    selectedBlockId.value = id
    if (sidebarTab.value === 'design') sidebarTab.value = 'blocks'
    toolsOpen.value = false
    mobileWorkspace.value = 'settings'
  }

  function deselectBlock(): void {
    selectedBlockId.value = null
    if (mobileWorkspace.value === 'settings') mobileWorkspace.value = 'preview'
  }

  /** Adds a block of a type at a position, if its limit allows; a second address takes the other role. */
  function addBlockAt(type: string, index: number): void {
    const blocks = form.value.blocks
    if (!canAddBlock(blocks, type)) {
      notify({ type: 'warning', message: t('editor.alreadyThere', { name: getBlockByType(type)?.name || type }) })
      return
    }
    const block = createBlock(type)
    if (!block) return
    if (type === 'invoice-meta') block.data.invoiceTitle = documentTitle(form.value.documentTypeId)
    if (type === 'address' && blocks.some(b => b.type === 'address' && (b.data.role || 'sender') === 'sender')) {
      Object.assign(block, createBlock('address', { role: 'receiver' }), { id: block.id })
    }
    blocks.splice(Math.max(0, Math.min(blocks.length, index)), 0, block)
    selectBlockById(block.id)
  }

  /** Adds a block from the library at the end. */
  function addBlock(blockType: { type: string }): void {
    addBlockAt(blockType.type, form.value.blocks.length)
  }

  function moveBlockTo(from: number, to: number): void {
    moveBlock(form.value.blocks, from, to)
  }

  function removeBlock(id: string): void {
    const index = form.value.blocks.findIndex(b => b.id === id)
    if (index === -1) return
    const [removed] = form.value.blocks.splice(index, 1)
    if (selectedBlockId.value === id) deselectBlock()
    if (removed) notify({ type: 'info', message: t('editor.removed', { name: blockDisplayName(removed) }) })
  }

  function duplicateSelected(): void {
    const block = selectedBlock.value
    if (!block) return
    if (!canAddBlock(form.value.blocks, block.type)) {
      notify({ type: 'warning', message: t('editor.issues.once', { name: blockDisplayName(block) }) })
      return
    }
    const copy = duplicateBlock(block)
    const index = form.value.blocks.findIndex(b => b.id === block.id)
    form.value.blocks.splice(index + 1, 0, copy)
    selectedBlockId.value = copy.id
  }

  function updateMargins(patch: Partial<Margins>): void {
    Object.assign(form.value, patch)
  }

  /** Changes the document type; the title follows when it was the old type's name. */
  function changeDocumentType(typeId: number): void {
    const meta = form.value.blocks.find(b => b.type === 'invoice-meta')
    if (meta && (meta.data.invoiceTitle || '') === documentTitle(form.value.documentTypeId)) {
      meta.data.invoiceTitle = documentTitle(typeId)
    }
    form.value.documentTypeId = typeId
  }

  /** Puts a state from the undo history back. */
  function applyHistoryState(state: TemplateForm): void {
    form.value = state
    dropSelectionUnless(state.blocks)
  }

  return {
    selectedBlockId, sidebarTab, toolsOpen, mobileWorkspace, selectedBlock,
    setBlocks, updateBlock, selectBlockById, deselectBlock, addBlock, addBlockAt, moveBlockTo,
    removeBlock, duplicateSelected, updateMargins, changeDocumentType, applyHistoryState
  }
}
