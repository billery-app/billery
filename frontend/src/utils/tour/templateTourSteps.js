import { firstVisible, popoverText } from './tourStations.js'

/**
 * The templates tour (#14): six stations through the template list and the editor, with the
 * `prepare` hooks that open and close the editor (and its tools drawer) on the way. Started by
 * `runTemplateTour` in `tour.js`; it never starts by itself.
 */

/** The template editor is open (the tour opens it at its third station and closes it again before). */
function editorOpen() {
  return Boolean(document.querySelector('.template-editor'))
}

/**
 * Closes the template editor when the tour goes back to the template list. With unsaved changes
 * the editor asks first (its own dialog), so nothing is lost.
 */
function closeEditor() {
  if (editorOpen()) {
    /** @type {HTMLElement | null} */ (document.querySelector('[data-tour="editor-cancel"]'))?.click()
  }
}

/** Opens an invoice template (else the first template) in the editor, unless it is open already. */
function openEditor() {
  if (!editorOpen()) {
    const edit = /** @type {HTMLElement | null} */ (
      document.querySelector('[data-tour="template-edit"][data-document-type="1"]') ||
        document.querySelector('[data-tour="template-edit"]')
    )
    edit?.click()
  }
}

/** The logo box of the design tools, when it can be seen. */
function visibleLogo() {
  return firstVisible('[data-tour="editor-logo"]')
}

/**
 * Opens the editor and its tools on the design tab, so the logo station points at the logo box:
 * on a narrower screen the tools are a drawer behind "Werkzeuge", on a phone a workspace tab.
 * Resolves once the box can be seen, after one second at the latest (the station then points at
 * what is there).
 * @returns {Promise<void>}
 */
async function showLogo() {
  openEditor()
  await waitUntil(() => editorOpen())
  if (!visibleLogo()) {
    // driver.js sets aria-expanded on the element it highlights, so the editor's own class tells
    // whether the drawer is open
    const toggle = toolsDrawerOpen() ? undefined : firstVisible('[data-tour="editor-tools-toggle"]')
    const phoneTab = firstVisible('[data-tour="editor-workspace-tabs"] [aria-controls="template-editor-tools"]')
    ;/** @type {HTMLElement | undefined} */ (toggle || phoneTab)?.click()
  }
  await waitUntil(() => Boolean(visibleLogo()))
}

/** Whether the editor's tools drawer (narrower screens) is open. */
function toolsDrawerOpen() {
  return Boolean(document.querySelector('.template-editor .editor-body.tools-open'))
}

/**
 * Opens the editor and undoes what the logo station opened (the tools drawer, on a phone the
 * tools tab), so the preview can be seen.
 */
function openEditorWithoutTools() {
  openEditor()
  const open = toolsDrawerOpen()
    ? firstVisible('[data-tour="editor-tools-toggle"]')
    : firstVisible('[data-tour="editor-workspace-tabs"] [aria-controls="template-editor-preview"]:not(.active)')
  ;/** @type {HTMLElement | undefined} */ (open)?.click()
}

/**
 * Waits until a condition holds, checking every 50 ms, for one second at most.
 * @param {() => boolean} condition
 * @returns {Promise<void>}
 */
async function waitUntil(condition) {
  for (let waited = 0; waited < 1000 && !condition(); waited += 50) {
    await new Promise(resolve => setTimeout(resolve, 50))
  }
}

/**
 * The stations of the templates tour. `prepare` runs before a station is shown: the tour opens
 * the editor for the editor's stations and closes it for the list's.
 */
export const TEMPLATE_TOUR_STEPS = [
  {
    route: { path: '/templates' },
    prepare: closeEditor,
    element: '[data-tour="template-new"]',
    popover: popoverText('tour.templates.list')
  },
  {
    route: { path: '/templates' },
    prepare: closeEditor,
    element: '[data-tour="template-card"]',
    popover: popoverText('tour.templates.defaults')
  },
  {
    route: { path: '/templates' },
    prepare: openEditor,
    // the open tools; on a narrower screen the button that opens them, on a phone the tabs
    element: () =>
      firstVisible('[data-tour="editor-tools"]', '[data-tour="editor-tools-toggle"]', '[data-tour="editor-workspace-tabs"]'),
    popover: popoverText('tour.templates.tools')
  },
  {
    route: { path: '/templates' },
    prepare: showLogo,
    // the logo box of the design tab (open by default); should the tools stay closed, their button
    element: () => firstVisible('[data-tour="editor-logo"]', '[data-tour="editor-tools-toggle"]', '[data-tour="editor-workspace-tabs"]'),
    popover: popoverText('tour.templates.logo')
  },
  {
    route: { path: '/templates' },
    prepare: openEditorWithoutTools,
    element: () => firstVisible('[data-tour="editor-preview"]', '[data-tour="editor-workspace-tabs"]'),
    popover: popoverText('tour.templates.preview')
  },
  {
    route: { path: '/templates' },
    prepare: openEditor,
    element: '[data-tour="editor-actions"]',
    popover: popoverText('tour.templates.actions')
  }
]
