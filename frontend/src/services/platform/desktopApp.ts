/**
 * The few native functions the desktop app (Tauri) offers its pages (#22, #54): pick a folder,
 * show a file in the file manager, install an update. The shell allows exactly these calls to the
 * pages of the bundled backend (`app-desktop/capabilities/app-pages.json`, plugins dialog, opener
 * and updater, injected as `window.__TAURI__` because of `app.withGlobalTauri`). In a browser (self-host, SaaS) there is no
 * `window.__TAURI__`; `isDesktopApp()` is false and the pages keep their browser behaviour.
 */

/** What the updater reports while it downloads (`tauri-plugin-updater`). */
type DownloadEvent =
  | { event: 'Started', data: { contentLength?: number } }
  | { event: 'Progress', data: { chunkLength: number } }
  | { event: 'Finished' }

interface TauriUpdate {
  version: string
  downloadAndInstall(onEvent?: (event: DownloadEvent) => void): Promise<void>
}

interface TauriGlobals {
  dialog?: { open(options: { directory?: boolean, multiple?: boolean, defaultPath?: string, title?: string }): Promise<string | string[] | null> }
  opener?: { revealItemInDir(path: string): Promise<void>, openUrl(url: string): Promise<void> }
  updater?: { check(): Promise<TauriUpdate | null> }
}

function tauri(): TauriGlobals | undefined {
  return (window as unknown as { __TAURI__?: TauriGlobals }).__TAURI__
}

/** Whether the page runs in the desktop app with its native functions. */
export function isDesktopApp(): boolean {
  const api = tauri()
  return !!(api?.dialog && api?.opener)
}

/**
 * Lets the user choose a folder with the system's folder dialog.
 * @param defaultPath - the folder the dialog starts in
 * @param title - the dialog's title
 * @returns the absolute path, or null when cancelled or outside the desktop app
 */
export async function pickFolder(defaultPath?: string, title?: string): Promise<string | null> {
  const dialog = tauri()?.dialog
  if (!dialog) return null
  const chosen = await dialog.open({ directory: true, multiple: false, defaultPath: defaultPath || undefined, title })
  return typeof chosen === 'string' ? chosen : null
}

/**
 * Opens the folder of a file in the file manager, with the file selected.
 * @param path - the absolute path of the file (or folder)
 */
export async function showInFolder(path: string): Promise<void> {
  await tauri()?.opener?.revealItemInDir(path)
}

/**
 * Opens a `mailto:` address in the system's mail program. The desktop window does not follow a
 * plain `mailto:` link, so it goes through the opener plugin, which may open exactly the support
 * address (`capabilities/app-pages.json`). In a browser the caller keeps the normal link.
 * @param url - `mailto:support@billery.de?…`
 * @returns whether the desktop app opened it
 */
export async function openMail(url: string): Promise<boolean> {
  const opener = tauri()?.opener
  if (!opener?.openUrl) return false
  await opener.openUrl(url)
  return true
}

/** Open only canonical URLs within the two help trees allowed by app-pages.json. */
export async function openHelpPage(url: string): Promise<boolean> {
  const opener = tauri()?.opener
  if (!opener?.openUrl) return false
  let page: URL
  try {
    page = new URL(url)
  } catch {
    return false
  }
  if (page.origin !== 'https://billery.de' || page.username || page.password) return false
  if (!page.pathname.startsWith('/hilfe/') && !page.pathname.startsWith('/en/help/')) return false
  await opener.openUrl(page.href)
  return true
}

/** The project's pages on GitHub. */
export const PROJECT_URL = 'https://github.com/billery-app/billery'

/**
 * Opens one of the project's pages (documentation, licence, release notes) in the system's
 * browser. The desktop window does not follow a link that leaves the app, so it goes through the
 * opener plugin, which allows exactly {@link PROJECT_URL}/… (`capabilities/app-pages.json`). In a
 * browser the caller keeps the normal link.
 * @param url - an address below {@link PROJECT_URL}
 * @returns whether the desktop app opened it
 */
export async function openProjectPage(url: string): Promise<boolean> {
  const opener = tauri()?.opener
  if (!opener?.openUrl || !url.startsWith(`${PROJECT_URL}/`)) return false
  await opener.openUrl(url)
  return true
}

/** Whether this app can install an update itself (the desktop app with the updater plugin). */
export function canInstallUpdates(): boolean {
  return !!tauri()?.updater
}

/** What {@link installUpdate} did. */
export type UpdateResult = 'none' | 'installed'

/**
 * Downloads and installs the newest release (`latest.json` of the newest GitHub release; the
 * updater refuses an installer whose signature does not match the key built into the app). On
 * Windows the installer then takes over: the app ends (the shell stops the backend first) and
 * starts again in the new version. On Linux the new version replaces the old one and is used from
 * the next start.
 * @param onProgress - called with the downloaded share (0 to 1), or null while the size is unknown
 * @returns `none` when there is nothing to install, `installed` otherwise
 * @throws when there is no update for this kind of installation (an error naming the targets) or
 *   the download or the signature fails
 */
export async function installUpdate(onProgress?: (share: number | null) => void): Promise<UpdateResult> {
  const updater = tauri()?.updater
  if (!updater) return 'none'
  const update = await updater.check()
  if (!update) return 'none'
  let total = 0
  let done = 0
  await update.downloadAndInstall(event => {
    if (event.event === 'Started') total = event.data.contentLength ?? 0
    if (event.event === 'Progress') done += event.data.chunkLength
    onProgress?.(total > 0 ? Math.min(done / total, 1) : null)
  })
  return 'installed'
}
