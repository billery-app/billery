import { reactive } from 'vue'

/**
 * A question with "OK" / "Abbrechen" as a dialog of the app instead of the browser's `confirm()`
 * (#84): styled like the rest, readable in both languages and testable. `ConfirmHost.vue` (mounted
 * once in `App.vue`) shows it; callers simply `await askConfirm(...)`.
 *
 * Without a mounted host (a component mounted on its own in a unit test) the question falls back
 * to `window.confirm`, so such tests keep answering it the way they always did.
 */

export interface ConfirmRequest {
  message: string
  /** Text of the button that agrees; "OK" when not set. */
  confirmLabel?: string
  /** Shows the agreeing button as dangerous (deleting, cancelling). */
  danger?: boolean
}

interface OpenQuestion extends ConfirmRequest {
  resolve: (answer: boolean) => void
}

/** The question on screen, at most one at a time. */
export const confirmState = reactive<{ open: OpenQuestion | null; hosted: boolean }>({
  open: null,
  hosted: false
})

/**
 * Asks the user.
 * @returns `true` when they agree, `false` when they cancel (button, Escape, backdrop)
 */
export function askConfirm(request: ConfirmRequest | string): Promise<boolean> {
  const question = typeof request === 'string' ? { message: request } : request
  if (!confirmState.hosted) return Promise.resolve(window.confirm(question.message))
  confirmState.open?.resolve(false) // a new question replaces an unanswered one
  return new Promise(resolve => {
    confirmState.open = { ...question, resolve }
  })
}

/** Answers the open question (called by the host). */
export function answerConfirm(answer: boolean): void {
  const question = confirmState.open
  confirmState.open = null
  question?.resolve(answer)
}
