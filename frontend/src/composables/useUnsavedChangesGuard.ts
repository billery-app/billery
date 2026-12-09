import { computed, ref, watch, type ComputedRef, type Ref } from 'vue'

/** What the user chose in the unsaved-changes dialog; a clean form closes with 'discard'. */
export type CloseAction = 'save' | 'discard' | 'cancel'

/** The guard of an editor or form, see {@link useUnsavedChangesGuard}. */
export interface UnsavedChangesGuard {
  /** Whether the form differs from the last snapshot. */
  isDirty: ComputedRef<boolean>
  /** Whether the dialog asking what to do with the changes is shown. */
  showConfirm: Ref<boolean>
  /** Asks before closing: resolves at once with 'discard' when nothing changed. */
  requestClose: () => Promise<CloseAction>
  /** Takes the current form as the unchanged state (after loading). */
  snapshot: () => void
  /** Takes the current form as the unchanged state (after saving). */
  markSaved: () => void
  /** The dialog's answer: hides it and settles the pending {@link requestClose}. */
  resolve: (action: CloseAction) => void
}

/**
 * Notices unsaved changes of a form by comparing it, as JSON, with a snapshot, and asks before
 * the form closes over them. Used by the template editor (its backdrop click and "Abbrechen").
 *
 * @param getForm returns the form to watch (null while there is none)
 * @returns the guard
 */
export function useUnsavedChangesGuard(getForm: () => unknown): UnsavedChangesGuard {
  const originalJson = ref<string | null>(null)
  const currentJson = ref<string | null>(null)
  const showConfirm = ref(false)
  let resolver: ((action: CloseAction) => void) | null = null

  function stringifyForm(): string | null {
    const form = typeof getForm === 'function' ? getForm() : null
    return form ? JSON.stringify(form) : null
  }

  watch(
    () => stringifyForm(),
    (json) => { currentJson.value = json },
    { immediate: true }
  )

  const isDirty = computed(() => {
    if (originalJson.value === null || currentJson.value === null) return false
    return originalJson.value !== currentJson.value
  })

  function snapshot(): void {
    originalJson.value = stringifyForm()
  }

  function requestClose(): Promise<CloseAction> {
    if (!isDirty.value) return Promise.resolve('discard')
    showConfirm.value = true
    return new Promise((resolve) => { resolver = resolve })
  }

  function resolve(action: CloseAction): void {
    showConfirm.value = false
    if (resolver) {
      const pending = resolver
      resolver = null
      pending(action)
    }
  }

  return { isDirty, showConfirm, requestClose, snapshot, markSaved: snapshot, resolve }
}
