import { computed, ref, type ComputedRef } from 'vue'

/** Settings of {@link useHistory}. */
export interface HistoryOptions {
  /** Maximum number of steps kept. */
  limit?: number
  /** Changes closer than this (milliseconds) become one step. */
  mergeWindowMs?: number
  /** The clock (tests). */
  now?: () => number
}

/** Puts a restored state back into the editor. */
// eslint-disable-next-line @typescript-eslint/no-explicit-any -- the state is the editor's own JSON
export type ApplyState = (state: any) => void

/** Undo and redo of one editor, see {@link useHistory}. */
export interface History {
  canUndo: ComputedRef<boolean>
  canRedo: ComputedRef<boolean>
  /** Starts a fresh history with the given (JSON-serialisable) state as the only entry. */
  reset: (state: unknown) => void
  /** Records a new state (ignored while restoring or when nothing changed). */
  record: (state: unknown) => void
  /** Restores the previous state through `apply`; false when there is none. */
  undo: (apply: ApplyState) => boolean
  /** Restores the next state through `apply`; false when there is none. */
  redo: (apply: ApplyState) => boolean
  /** Whether a restore is being applied right now. */
  isRestoring: () => boolean
}

/**
 * Undo/redo for an editor whose whole state can be serialised.
 *
 * The editor calls `record` after every change; changes that arrive within `mergeWindowMs` of
 * each other (typing in a field) are merged into one step. `undo` / `redo` hand the state to
 * restore to `apply`; the change that causes is not recorded again (`isRestoring`).
 *
 * @param options limit, merge window and clock
 * @returns the history
 */
export function useHistory({ limit = 100, mergeWindowMs = 600, now = () => Date.now() }: HistoryOptions = {}): History {
  const stack = ref<string[]>([])
  const index = ref(-1)
  let lastRecordAt = 0
  let restoring = false

  function reset(state: unknown): void {
    stack.value = [JSON.stringify(state)]
    index.value = 0
    lastRecordAt = 0
  }

  function record(state: unknown): void {
    if (restoring) return
    const json = JSON.stringify(state)
    if (stack.value[index.value] === json) return
    const time = now()
    const merge = index.value > 0 && time - lastRecordAt < mergeWindowMs
    const kept = stack.value.slice(0, index.value + (merge ? 0 : 1))
    kept.push(json)
    while (kept.length > limit) kept.shift()
    stack.value = kept
    index.value = kept.length - 1
    lastRecordAt = time
  }

  /** Restores the state at `target` through `apply` without recording it. */
  function go(target: number, apply: ApplyState): boolean {
    const json = stack.value[target]
    if (json === undefined) return false
    index.value = target
    lastRecordAt = 0
    restoring = true
    try {
      apply(JSON.parse(json))
    } finally {
      restoring = false
    }
    return true
  }

  return {
    canUndo: computed(() => index.value > 0),
    canRedo: computed(() => index.value < stack.value.length - 1),
    reset,
    record,
    undo: (apply) => go(index.value - 1, apply),
    redo: (apply) => go(index.value + 1, apply),
    isRestoring: () => restoring
  }
}
