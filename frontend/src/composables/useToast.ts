import { reactive } from 'vue'

/**
 * Short notices at the bottom of the screen (#72, #84): "RE-2026-007 als bezahlt erfasst" with an
 * optional action ("Rückgängig"). One list for the whole app, shown by `components/ui/ToastHost.vue`
 * (mounted once in `App.vue`); replaces `alert()` for messages that need no answer.
 *
 * A toast disappears after its time unless the pointer or the focus rests on it; its action closes
 * it. Screen readers hear it (`role="status"`, an error as `role="alert"`).
 */

export interface ToastAction {
  /** Button text, e.g. "Rückgängig". */
  label: string
  /** Runs once when the button is pressed; the toast closes first. */
  run: () => void | Promise<void>
}

export interface Toast {
  id: number
  message: string
  kind: 'info' | 'success' | 'error'
  action?: ToastAction
  /** Milliseconds until it closes by itself. */
  timeout: number
}

/** Long enough to read and to press "Rückgängig". */
export const DEFAULT_TIMEOUT = 8000

/** The visible toasts, oldest first. */
export const toasts = reactive<Toast[]>([])

const timers = new Map<number, ReturnType<typeof setTimeout>>()
let nextId = 1

/** Closes a toast (its timer too). */
export function dismissToast(id: number): void {
  clearTimeout(timers.get(id))
  timers.delete(id)
  const index = toasts.findIndex(toast => toast.id === id)
  if (index >= 0) toasts.splice(index, 1)
}

/** Stops the timer while the user rests on the toast. */
export function holdToast(id: number): void {
  clearTimeout(timers.get(id))
  timers.delete(id)
}

/** Starts (again) the timer of a toast. */
export function releaseToast(id: number): void {
  const toast = toasts.find(t => t.id === id)
  if (!toast || timers.has(id)) return
  timers.set(id, setTimeout(() => dismissToast(id), toast.timeout))
}

/**
 * Shows a toast.
 * @returns its id, for {@link dismissToast}
 */
export function showToast(
  message: string,
  options: { kind?: Toast['kind']; action?: ToastAction; timeout?: number } = {}
): number {
  const toast: Toast = {
    id: nextId++,
    message,
    kind: options.kind ?? 'info',
    action: options.action,
    timeout: options.timeout ?? DEFAULT_TIMEOUT
  }
  toasts.push(toast)
  releaseToast(toast.id)
  return toast.id
}

/** Presses the action of a toast: closes it, then runs the action once. */
export async function runToastAction(id: number): Promise<void> {
  const toast = toasts.find(t => t.id === id)
  if (!toast?.action) return
  const { run } = toast.action
  dismissToast(id)
  await run()
}
