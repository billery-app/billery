import { ref, type Ref } from 'vue'
import { MOVE_TYPE } from './BlockOutline.vue'

/** What a drop on the page asks the editor to do. */
export interface SheetDropActions {
  /** A block of the page was dragged to another position. */
  move: (from: number, to: number) => void
  /** A block type from the library was dropped at a position. */
  add: (type: string, index: number) => void
}

/**
 * Dragging blocks on the template editor's page (out of `TemplateCanvas`, #84). A block of the
 * page is dragged with {@link MOVE_TYPE} and its index; the block library drags `block-type` with
 * the type as JSON. While something is over the page, `dropIndex` is the position it would land
 * at: before the block under the pointer, or after the last one.
 *
 * @param container the page's scroll container, which holds the `.preview-block-wrapper`s
 * @param blockCount the number of blocks, the position after the last one
 * @param on what a drop does
 * @returns the drop position and the event handlers for the blocks and the container
 */
export function useSheetDrop(container: Ref<HTMLElement | null>, blockCount: () => number, on: SheetDropActions) {
  const dropIndex = ref<number | null>(null)

  function onBlockDragStart(event: DragEvent, index: number, name: string): void {
    if (!event.dataTransfer) return
    event.dataTransfer.effectAllowed = 'move'
    event.dataTransfer.setData(MOVE_TYPE, String(index))
    event.dataTransfer.setData('text/plain', name)
  }

  /** Drop position from the pointer: before the block under it, or after the last one. */
  function dropIndexFromEvent(event: DragEvent): number {
    const wrappers = Array.from(container.value?.querySelectorAll('.preview-block-wrapper') ?? [])
    for (const [i, el] of wrappers.entries()) {
      const rect = el.getBoundingClientRect()
      if (event.clientY < rect.top + rect.height / 2) return i
    }
    return wrappers.length
  }

  function onSheetDragOver(event: DragEvent): void {
    const types = Array.from(event.dataTransfer?.types ?? [])
    if (event.dataTransfer) event.dataTransfer.dropEffect = types.includes(MOVE_TYPE) ? 'move' : 'copy'
    dropIndex.value = dropIndexFromEvent(event)
  }

  function onSheetDragLeave(event: DragEvent): void {
    // dragleave also fires when entering a child; only reset when leaving the container.
    if (!container.value?.contains(event.relatedTarget as Node | null)) dropIndex.value = null
  }

  function onSheetDrop(event: DragEvent): void {
    const index = dropIndex.value ?? blockCount()
    dropIndex.value = null
    const moved = event.dataTransfer?.getData(MOVE_TYPE) ?? ''
    if (moved !== '') {
      const from = Number(moved)
      on.move(from, from < index ? index - 1 : index)
      return
    }
    const raw = event.dataTransfer?.getData('block-type')
    if (!raw) return
    try {
      on.add((JSON.parse(raw) as { type: string }).type, index)
    } catch (e) {
      console.error('Failed to parse dropped block:', e)
    }
  }

  return { dropIndex, onBlockDragStart, onSheetDragOver, onSheetDragLeave, onSheetDrop }
}
