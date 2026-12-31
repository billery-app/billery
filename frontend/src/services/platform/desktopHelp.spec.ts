import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { afterEach, describe, expect, it, vi } from 'vitest'
import * as desktopApp from './desktopApp.ts'

/**
 * The desktop window may open the end-user help on billery.de (user docs): `openHelpPage` in
 * `desktopApp.ts` and the opener scope in `app-desktop/capabilities/app-pages.json` allow exactly
 * the help paths `https://billery.de/hilfe/…` and `https://billery.de/en/help/…`, nothing broader.
 */
type TauriWindow = Window & { __TAURI__?: unknown }
type OpenHelpPage = (url: string) => Promise<boolean>

const CAPABILITY = resolve(process.cwd(), '../app-desktop/capabilities/app-pages.json') // vitest runs in frontend/
const HELP_SCOPES = ['https://billery.de/hilfe/*', 'https://billery.de/en/help/*']
const KNOWN_SCOPES = ['mailto:support@billery.de', 'https://github.com/billery-app/billery/*', ...HELP_SCOPES]

/** The opener function under test, looked up so that a missing export fails at an assertion. */
function openHelpPage(): OpenHelpPage | undefined {
  return (desktopApp as unknown as { openHelpPage?: OpenHelpPage }).openHelpPage
}

describe('desktopApp: help pages', () => {
  afterEach(() => { delete (window as TauriWindow).__TAURI__ })

  it('opens the help pages on billery.de through the opener and nothing outside them', async () => {
    const open = openHelpPage()
    expect(typeof open).toBe('function')
    if (!open) return
    expect(await open('https://billery.de/hilfe/')).toBe(false) // plain browser: the link itself works
    const openUrl = vi.fn().mockResolvedValue(undefined)
    ;(window as TauriWindow).__TAURI__ = { dialog: { open: vi.fn() }, opener: { revealItemInDir: vi.fn(), openUrl } }

    const allowed = [
      'https://billery.de/hilfe/',
      'https://billery.de/en/help/',
      'https://billery.de/hilfe/verfahrensdokumentation/',
      'https://billery.de/en/help/quick-start/'
    ]
    for (const url of allowed) expect(await open(url), url).toBe(true)
    const refused = [
      'https://billery.de/',
      'https://billery.de/hilfe',
      'https://billery.de/hilfe-evil/',
      'https://billery.de/en/',
      'http://billery.de/hilfe/',
      'https://billery.de.evil.com/hilfe/',
      'https://evil.com/https://billery.de/hilfe/',
      'https://github.com/billery-app/billery/blob/main/docs/README.md',
      'https://example.com/'
    ]
    for (const url of refused) expect(await open(url), url).toBe(false)
    expect(openUrl.mock.calls.map(call => call[0])).toEqual(allowed)
  })

  it('lets the desktop capability open exactly the help paths, without a broader opener permission', () => {
    const capability = JSON.parse(readFileSync(CAPABILITY, 'utf8')) as { permissions: unknown[] }
    const openerStrings = capability.permissions.filter(
      (entry): entry is string => typeof entry === 'string' && entry.startsWith('opener:')
    )
    expect(openerStrings).toEqual(['opener:allow-reveal-item-in-dir'])

    const openUrlEntries = capability.permissions.filter(
      entry => typeof entry === 'object' && entry !== null && (entry as { identifier?: unknown }).identifier === 'opener:allow-open-url'
    ) as { allow?: { url?: unknown }[], deny?: unknown }[]
    expect(openUrlEntries).toHaveLength(1)
    const urls = (openUrlEntries[0]?.allow ?? []).map(scope => scope.url)
    for (const scope of HELP_SCOPES) expect(urls).toContain(scope)
    expect(urls.filter(url => typeof url !== 'string' || !KNOWN_SCOPES.includes(url))).toEqual([])

    const otherOpener = capability.permissions.filter(entry => {
      const id = typeof entry === 'string' ? entry : (entry as { identifier?: unknown }).identifier
      return typeof id === 'string' && id.startsWith('opener:') && id !== 'opener:allow-reveal-item-in-dir' && id !== 'opener:allow-open-url'
    })
    expect(otherOpener).toEqual([])
  })
})
