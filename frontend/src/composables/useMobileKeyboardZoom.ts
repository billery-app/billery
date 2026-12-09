import { onBeforeUnmount, onMounted } from 'vue'

/**
 * Some mobile browsers (iOS Safari above all) leave the page magnified after a text field lost the
 * focus or the software keyboard was dismissed. This composable remembers the page's scale when a
 * text field of the form gets the focus, notices when the keyboard closes or the focus leaves the
 * form, and then pins the viewport to the remembered scale for a moment
 * ({@link VIEWPORT_SCALE_CONSTRAINT_MS}) before restoring the app's own viewport settings, so pinch
 * zoom stays available. Out of `DocumentModal.vue` (#84).
 *
 * The keyboard is detected by the VirtualKeyboard API where it exists (Chromium) and otherwise by
 * the visual viewport shrinking by at least {@link KEYBOARD_VIEWPORT_DELTA} pixels; a close is
 * only acted on once the viewport stayed expanded for {@link KEYBOARD_CLOSE_SETTLE_MS}.
 */

/** Pixels the viewport must shrink (keyboard open) or grow again (keyboard closed). */
export const KEYBOARD_VIEWPORT_DELTA = 100
/** How long a keyboard close must last before the scale is reset. */
export const KEYBOARD_CLOSE_SETTLE_MS = 160
/** How long the viewport stays pinned; iOS applies viewport changes after its keyboard animation. */
export const VIEWPORT_SCALE_CONSTRAINT_MS = 600

const TEXT_FIELD =
  'input:not([type="button"]):not([type="submit"]):not([type="reset"]):not([type="checkbox"])' +
  ':not([type="radio"]):not([type="file"]):not([type="hidden"]), textarea'

/** The part of the VirtualKeyboard API (not yet in the DOM types) this composable uses. */
interface VirtualKeyboard extends EventTarget {
  readonly boundingRect?: { readonly height: number }
}

/** The handlers the form binds to `@focusin` / `@focusout`, and a reset for when it closes. */
export interface MobileKeyboardZoom {
  onFieldFocus: (event: FocusEvent) => void
  onFieldBlur: (event: FocusEvent) => void
  reset: () => void
}

function isTextField(element: EventTarget | null): element is Element {
  return element instanceof Element && element.matches(TEXT_FIELD)
}

function viewportHeight(): number {
  return window.visualViewport?.height || window.innerHeight
}

function currentScale(): number {
  return window.visualViewport?.scale || 1
}

function viewportMetaTag(): HTMLMetaElement | null {
  return document.querySelector<HTMLMetaElement>('meta[name="viewport"]')
}

/**
 * Installs the workaround for the component that calls it (listeners from mount to unmount).
 *
 * @param isActive whether the form is shown; nothing is reset while it is hidden
 * @returns the focus handlers and a reset
 */
export function useMobileKeyboardZoom(isActive: () => boolean): MobileKeyboardZoom {
  let focusScale: number | null = null
  let focusHeight: number | null = null
  let keyboardOpen = false
  let keyboardOpenHeight: number | null = null
  let closeCheck: number | null = null
  let pinnedMeta: HTMLMetaElement | null = null
  let originalContent: string | null = null
  let unpinTimer: number | null = null
  let virtualKeyboard: VirtualKeyboard | null = null

  function restoreViewportMeta(): void {
    if (unpinTimer !== null) {
      window.clearTimeout(unpinTimer)
      unpinTimer = null
    }
    if (pinnedMeta && originalContent !== null) {
      pinnedMeta.content = originalContent
    }
    pinnedMeta = null
    originalContent = null
  }

  /** Pins the viewport to `scale` for a moment, then gives the app its own settings back. */
  function restoreViewportScale(scale: number): void {
    const meta = viewportMetaTag()
    if (!meta) return
    restoreViewportMeta()
    const content = meta.content
    const base = content
      .split(',')
      .map(directive => directive.trim())
      .filter(directive => directive && !/^(initial|minimum|maximum)-scale\s*=/i.test(directive))
    const target = Number(scale.toFixed(3))
    pinnedMeta = meta
    originalContent = content
    meta.content = [...base, `initial-scale=${target}`, `minimum-scale=${target}`, `maximum-scale=${target}`].join(', ')
    unpinTimer = window.setTimeout(restoreViewportMeta, VIEWPORT_SCALE_CONSTRAINT_MS)
  }

  function clearCloseCheck(): void {
    if (closeCheck !== null) {
      window.clearTimeout(closeCheck)
      closeCheck = null
    }
  }

  function tracking(): boolean {
    return isActive() && keyboardOpen && focusScale !== null
  }

  function completeKeyboardClose(): void {
    if (!tracking() || focusScale === null) return
    const scale = focusScale
    keyboardOpen = false
    keyboardOpenHeight = null
    restoreViewportScale(scale)
  }

  /** Acts on a keyboard close only if the viewport is still expanded after it settled. */
  function scheduleCloseCheck(): void {
    clearCloseCheck()
    closeCheck = window.setTimeout(() => {
      closeCheck = null
      if (!tracking() || keyboardOpenHeight === null) return
      if (viewportHeight() - keyboardOpenHeight >= KEYBOARD_VIEWPORT_DELTA) {
        completeKeyboardClose()
      }
    }, KEYBOARD_CLOSE_SETTLE_MS)
  }

  function onViewportHeight(height: number): void {
    if (!isActive() || focusScale === null || focusHeight === null) return
    if (!keyboardOpen) {
      if (focusHeight - height >= KEYBOARD_VIEWPORT_DELTA) {
        keyboardOpen = true
        keyboardOpenHeight = height
      }
      return
    }
    keyboardOpenHeight = Math.min(keyboardOpenHeight ?? height, height)
    if (height - keyboardOpenHeight >= KEYBOARD_VIEWPORT_DELTA) {
      scheduleCloseCheck()
    } else {
      clearCloseCheck()
    }
  }

  function onViewportResize(): void {
    onViewportHeight(viewportHeight())
  }

  /** The VirtualKeyboard API reports a close independently of focus and viewport resizing. */
  function onKeyboardGeometryChange(): void {
    if (!isActive() || focusScale === null || !virtualKeyboard) return
    const keyboardHeight = Number(virtualKeyboard.boundingRect?.height) || 0
    clearCloseCheck()
    if (keyboardHeight > 0) {
      if (!keyboardOpen) {
        keyboardOpen = true
        keyboardOpenHeight = viewportHeight()
      }
      return
    }
    if (!keyboardOpen) return
    closeCheck = window.setTimeout(() => {
      closeCheck = null
      if ((Number(virtualKeyboard?.boundingRect?.height) || 0) === 0) {
        completeKeyboardClose()
      }
    }, KEYBOARD_CLOSE_SETTLE_MS)
  }

  function onFieldFocus(event: FocusEvent): void {
    // the scale before any zoom is kept while the user moves between fields
    if (!isTextField(event.target) || focusScale !== null) return
    restoreViewportMeta()
    focusScale = currentScale()
    focusHeight = viewportHeight()
    keyboardOpen = false
    keyboardOpenHeight = null
  }

  function onFieldBlur(event: FocusEvent): void {
    if (!isTextField(event.target)) return
    const form = event.currentTarget
    if (isTextField(event.relatedTarget) && form instanceof Element && form.contains(event.relatedTarget)) {
      return
    }
    const scale = focusScale
    clearCloseCheck()
    focusScale = null
    focusHeight = null
    keyboardOpen = false
    keyboardOpenHeight = null
    if (scale !== null && currentScale() > scale + 0.01) {
      restoreViewportScale(scale)
    }
  }

  function reset(): void {
    clearCloseCheck()
    focusScale = null
    focusHeight = null
    keyboardOpen = false
    keyboardOpenHeight = null
    restoreViewportMeta()
  }

  // older browsers (and test fakes) may lack addEventListener on these objects: optional calls
  onMounted(() => {
    virtualKeyboard = (navigator as Navigator & { virtualKeyboard?: VirtualKeyboard }).virtualKeyboard ?? null
    window.addEventListener('resize', onViewportResize)
    window.visualViewport?.addEventListener?.('resize', onViewportResize)
    virtualKeyboard?.addEventListener?.('geometrychange', onKeyboardGeometryChange)
  })

  onBeforeUnmount(() => {
    window.removeEventListener('resize', onViewportResize)
    window.visualViewport?.removeEventListener?.('resize', onViewportResize)
    virtualKeyboard?.removeEventListener?.('geometrychange', onKeyboardGeometryChange)
    virtualKeyboard = null
    reset()
  })

  return { onFieldFocus, onFieldBlur, reset }
}
