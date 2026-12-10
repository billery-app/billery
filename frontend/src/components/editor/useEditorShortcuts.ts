import { onBeforeUnmount, onMounted } from 'vue'

/** What the shortcuts act on; the editor passes its state and operations. */
export interface ShortcutTargets {
  /** A dialog (unsaved changes, PDF preview) is open: the editor's keys are off. */
  dialogOpen: () => boolean
  /** The unsaved-changes dialog is open: it handles Esc itself. */
  confirmOpen: () => boolean
  pdfOpen: () => boolean
  closePdf: () => void
  /** The index of the selected block, or -1. */
  selectedIndex: () => number
  save: () => void
  undo: () => void
  redo: () => void
  duplicate: () => void
  remove: () => void
  move: (from: number, to: number) => void
  deselect: () => void
}

/** Whether the event comes from a text field (which handles its own keys). */
function isTyping(event: KeyboardEvent): boolean {
  const el = event.target as HTMLElement | null
  return !!el && (el.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName))
}

/** Whether the event comes from inside an element matching the selector. */
function within(event: KeyboardEvent, selector: string): boolean {
  const el = event.target as HTMLElement | null
  return !!el?.closest?.(selector)
}

/**
 * The template editor's keyboard (out of `TemplateEditor`, #84): Ctrl/Cmd+S saves (also while
 * typing); outside text fields Ctrl/Cmd+Z / Shift+Z / Y undo and redo, Ctrl/Cmd+D duplicates the
 * selected block, Delete / Backspace removes it and Alt+↑/↓ moves it (the outline has its own
 * keys). Esc, on the window, closes the PDF preview first and then deselects the block.
 *
 * @param on the editor's state and operations
 * @returns the handler for the editor's own `keydown`
 */
export function useEditorShortcuts(on: ShortcutTargets) {
  function onKeydown(event: KeyboardEvent): void {
    if (on.dialogOpen()) return
    const mod = event.ctrlKey || event.metaKey
    const key = event.key.toLowerCase()
    if (mod && key === 's') {
      event.preventDefault()
      on.save()
      return
    }
    if (isTyping(event)) return
    const index = on.selectedIndex()
    if (mod && key === 'z') {
      event.preventDefault()
      if (event.shiftKey) on.redo()
      else on.undo()
    } else if (mod && key === 'y') {
      event.preventDefault()
      on.redo()
    } else if (mod && key === 'd' && index !== -1) {
      event.preventDefault()
      on.duplicate()
    } else if ((event.key === 'Delete' || event.key === 'Backspace') && index !== -1 && !within(event, '.block-outline')) {
      event.preventDefault()
      on.remove()
    } else if (event.altKey && (event.key === 'ArrowUp' || event.key === 'ArrowDown') && index !== -1 && !within(event, '.block-outline')) {
      event.preventDefault()
      on.move(index, index + (event.key === 'ArrowUp' ? -1 : 1))
    }
  }

  /** Esc closes the PDF preview, then deselects (dialogs handle Esc themselves). */
  function onWindowKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Escape' || on.confirmOpen()) return
    if (on.pdfOpen()) {
      on.closePdf()
    } else if (on.selectedIndex() !== -1 && !within(event, '.variable-picker')) {
      on.deselect()
    }
  }

  onMounted(() => window.addEventListener('keydown', onWindowKeydown))
  onBeforeUnmount(() => window.removeEventListener('keydown', onWindowKeydown))

  return { onKeydown }
}
