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
  /** Text of the explicit declining button; "Abbrechen" when not set. */
  cancelLabel?: string
  /** Shows the agreeing button as dangerous (deleting, cancelling). */
  danger?: boolean
  /** Shows the explicit declining button as dangerous (discarding saved work). */
  cancelDanger?: boolean
}

/** Whether the user agreed, explicitly declined, or dismissed the question without choosing. */
export type ConfirmChoice = 'confirm' | 'cancel' | 'dismiss'

interface OpenQuestion extends ConfirmRequest {
  resolve: (answer: ConfirmChoice) => void
}

/** The question on screen, at most one at a time. */
export const confirmState = reactive<{ open: OpenQuestion | null; hosted: boolean }>({
  open: null,
  hosted: false
})

/**
 * Asks the user and distinguishes an explicit declining-button click from dismissing the dialog.
 * @returns the button choice, or `dismiss` for Escape, backdrop or a replaced question
 */
export function askConfirmChoice(request: ConfirmRequest | string): Promise<ConfirmChoice> {
  const question = typeof request === 'string' ? { message: request } : request
  if (!confirmState.hosted) {
    // Native confirm cannot distinguish an explicit decline from Escape or backdrop dismissal.
    // Treat its negative answer as dismissal so a destructive action still needs an explicit button.
    return Promise.resolve(window.confirm(question.message) ? 'confirm' : 'dismiss')
  }
  confirmState.open?.resolve('dismiss') // a new question replaces an unanswered one
  return new Promise(resolve => {
    confirmState.open = { ...question, resolve }
  })
}

/** Asks a yes/no question; existing callers need not care how it was dismissed. */
export function askConfirm(request: ConfirmRequest | string): Promise<boolean> {
  return askConfirmChoice(request).then(answer => answer === 'confirm')
}

/** Answers the open question (called by the host). */
export function answerConfirm(answer: boolean | ConfirmChoice): void {
  const question = confirmState.open
  confirmState.open = null
  const choice = typeof answer === 'boolean'
    ? answer ? 'confirm' : 'dismiss'
    : answer
  question?.resolve(choice)
}
