import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../../services/platform/baseService.js'
import { session } from '../../services/platform/session.js'
import { saveBlob } from '../../utils/saveDownload.ts'
import ExportSettings from './ExportSettings.vue'

vi.mock('../../services/platform/baseService.js', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../../utils/saveDownload.ts', () => ({ saveBlob: vi.fn() }))

/**
 * #75 under Einstellungen → Daten & Export: the action "Unterlagen für die Betriebsprüfung" (a ZIP
 * of a period: GoBD export, pre-filled Verfahrensdokumentation, change log) and the
 * Verfahrensdokumentation on its own, each as DOCX (default) or ODT. In the browser both are
 * downloads (`GET /export/audit-package`, `GET /export/procedure-documentation`, `format` in the
 * query); in the desktop app the user picks a folder and the backend writes the file
 * (`POST /desktop/export/…` with `format` and `directory` in the body and the window's token).
 */

/** An empty but complete ZIP (a DOCX / ODT is a ZIP as well). */
const EMPTY_ZIP = new Uint8Array([0x50, 0x4b, 0x05, 0x06, ...new Array(18).fill(0)])

const FORMAT = '[data-testid="procedure-format"]'
const FROM = '[data-testid="audit-from"]'
const TO = '[data-testid="audit-to"]'
const PACKAGE = '[data-testid="audit-package-button"]'
const SINGLE = '[data-testid="procedure-doc-button"]'
const PACKAGE_SAVED = '[data-testid="audit-saved"]'
const SINGLE_SAVED = '[data-testid="procedure-saved"]'
const TOKEN = '0123456789abcdef0123'

type Tauri = { dialog: { open: ReturnType<typeof vi.fn> }, opener: { revealItemInDir: ReturnType<typeof vi.fn> } }

function render(): VueWrapper {
  return mount(ExportSettings)
}

/** Chooses the format and, for the package, the period. */
async function choose(wrapper: VueWrapper, format: 'docx' | 'odt'): Promise<void> {
  expect(wrapper.find(FORMAT).exists()).toBe(true)
  await wrapper.get(FORMAT).setValue(format)
  expect(wrapper.find(FROM).exists()).toBe(true)
  await wrapper.get(FROM).setValue('2026-01-01')
  expect(wrapper.find(TO).exists()).toBe(true)
  await wrapper.get(TO).setValue('2026-12-31')
}

function desktop(): Tauri {
  const tauri: Tauri = {
    dialog: { open: vi.fn().mockResolvedValue('C:\\Belege') },
    opener: { revealItemInDir: vi.fn().mockResolvedValue(undefined) }
  }
  ;(window as unknown as { __TAURI__?: Tauri }).__TAURI__ = tauri
  window.sessionStorage.setItem('billery.desktopToken', TOKEN)
  return tauri
}

describe('tax audit documents (#75)', () => {
  beforeEach(() => {
    vi.mocked(apiClient.get).mockResolvedValue({ data: new Blob([EMPTY_ZIP]) } as never)
  })

  afterEach(() => {
    delete (window as unknown as { __TAURI__?: Tauri }).__TAURI__
    window.sessionStorage.clear()
    vi.mocked(apiClient.get).mockReset()
    vi.mocked(apiClient.post).mockReset()
    vi.mocked(saveBlob).mockReset()
    session.mode = 'selfhost'
    session.memberships = []
    session.activeTenantId = null
  })

  it.each([
    ['OWNER', true, true],
    ['ADMIN', true, true],
    ['BOOKKEEPER', false, false],
    ['ACCOUNTANT', true, false],
    ['READER', false, false]
  ])('offers SaaS %s the package: %s, the Verfahrensdokumentation on its own: %s', (role, audit, single) => {
    session.mode = 'saas'
    session.memberships = [{ tenantId: 1, tenantName: 'Eins', role }]
    session.activeTenantId = 1
    const wrapper = render()
    expect(wrapper.find(PACKAGE).exists()).toBe(audit)
    expect(wrapper.find(FORMAT).exists()).toBe(audit)
    expect(wrapper.find(SINGLE).exists()).toBe(single)
  })

  it.each(['docx', 'odt'] as const)('downloads the audit package as %s for the chosen period', async (format) => {
    const wrapper = render()
    await choose(wrapper, format)
    expect(wrapper.find(PACKAGE).exists()).toBe(true)
    await wrapper.get(PACKAGE).trigger('click')
    await flushPromises()

    expect(apiClient.get).toHaveBeenCalledWith(
      '/export/audit-package',
      expect.objectContaining({
        params: expect.objectContaining({ from: '2026-01-01', to: '2026-12-31', format }),
        responseType: 'blob'
      })
    )
    expect(apiClient.post).not.toHaveBeenCalled()
    expect(saveBlob).toHaveBeenCalledWith(expect.any(Blob), expect.stringMatching(/2026-01-01_2026-12-31\.zip$/))
  })

  it.each([
    ['docx', /\.docx$/],
    ['odt', /\.odt$/]
  ] as const)('downloads the Verfahrensdokumentation on its own as %s', async (format, fileName) => {
    const wrapper = render()
    await choose(wrapper, format)
    expect(wrapper.find(SINGLE).exists()).toBe(true)
    await wrapper.get(SINGLE).trigger('click')
    await flushPromises()

    expect(apiClient.get).toHaveBeenCalledWith(
      '/export/procedure-documentation',
      expect.objectContaining({ params: expect.objectContaining({ format }), responseType: 'blob' })
    )
    expect(apiClient.get).not.toHaveBeenCalledWith('/export/audit-package', expect.anything())
    expect(saveBlob).toHaveBeenCalledWith(expect.any(Blob), expect.stringMatching(fileName))
  })

  it('offers DOCX unless the user picks ODT', async () => {
    const wrapper = render()
    expect(wrapper.find(FORMAT).exists()).toBe(true)
    expect((wrapper.get(FORMAT).element as HTMLSelectElement).value).toBe('docx')
    expect(wrapper.find(SINGLE).exists()).toBe(true)
    await wrapper.get(SINGLE).trigger('click')
    await flushPromises()
    expect(apiClient.get).toHaveBeenCalledWith(
      '/export/procedure-documentation',
      expect.objectContaining({ params: expect.objectContaining({ format: 'docx' }) })
    )
  })

  it.each(['docx', 'odt'] as const)('writes the audit package as %s into a folder in the desktop app', async (format) => {
    const tauri = desktop()
    vi.mocked(apiClient.post).mockResolvedValue({ data: { path: 'C:\\Belege\\Betriebspruefung_2026-01-01_2026-12-31.zip' } } as never)
    const wrapper = render()
    await choose(wrapper, format)
    expect(wrapper.find(PACKAGE).exists()).toBe(true)
    await wrapper.get(PACKAGE).trigger('click')
    await flushPromises()

    expect(tauri.dialog.open).toHaveBeenCalled()
    expect(apiClient.post).toHaveBeenCalledWith(
      '/desktop/export/audit-package',
      expect.objectContaining({ from: '2026-01-01', to: '2026-12-31', format, directory: 'C:\\Belege' }),
      expect.objectContaining({ headers: expect.objectContaining({ 'X-Desktop-Token': TOKEN }) })
    )
    expect(apiClient.get).not.toHaveBeenCalledWith('/export/audit-package', expect.anything())
    expect(saveBlob).not.toHaveBeenCalled()
    expect(wrapper.find(PACKAGE_SAVED).exists()).toBe(true)
    expect(wrapper.get(PACKAGE_SAVED).text()).toContain('Betriebspruefung_2026-01-01_2026-12-31.zip')
    expect(wrapper.find(`${PACKAGE_SAVED} button`).exists()).toBe(true)
    await wrapper.get(`${PACKAGE_SAVED} button`).trigger('click')
    expect(tauri.opener.revealItemInDir).toHaveBeenCalledWith('C:\\Belege\\Betriebspruefung_2026-01-01_2026-12-31.zip')
  })

  it.each(['docx', 'odt'] as const)('writes the Verfahrensdokumentation as %s into a folder in the desktop app', async (format) => {
    const tauri = desktop()
    const path = `C:\\Belege\\Verfahrensdokumentation.${format}`
    vi.mocked(apiClient.post).mockResolvedValue({ data: { path } } as never)
    const wrapper = render()
    await choose(wrapper, format)
    expect(wrapper.find(SINGLE).exists()).toBe(true)
    await wrapper.get(SINGLE).trigger('click')
    await flushPromises()

    expect(tauri.dialog.open).toHaveBeenCalled()
    expect(apiClient.post).toHaveBeenCalledWith(
      '/desktop/export/procedure-documentation',
      expect.objectContaining({ format, directory: 'C:\\Belege' }),
      expect.objectContaining({ headers: expect.objectContaining({ 'X-Desktop-Token': TOKEN }) })
    )
    expect(apiClient.get).not.toHaveBeenCalledWith('/export/procedure-documentation', expect.anything())
    expect(saveBlob).not.toHaveBeenCalled()
    expect(wrapper.find(SINGLE_SAVED).exists()).toBe(true)
    expect(wrapper.get(SINGLE_SAVED).text()).toContain(`Verfahrensdokumentation.${format}`)
    expect(wrapper.find(`${SINGLE_SAVED} button`).exists()).toBe(true)
    await wrapper.get(`${SINGLE_SAVED} button`).trigger('click')
    expect(tauri.opener.revealItemInDir).toHaveBeenCalledWith(path)
  })

  it('refuses an inverted period without calling the server', async () => {
    const wrapper = render()
    expect(wrapper.find(FROM).exists()).toBe(true)
    await wrapper.get(FROM).setValue('2026-05-01')
    expect(wrapper.find(TO).exists()).toBe(true)
    await wrapper.get(TO).setValue('2026-01-01')
    expect(wrapper.find(PACKAGE).exists()).toBe(true)
    await wrapper.get(PACKAGE).trigger('click')
    await flushPromises()
    expect(apiClient.get).not.toHaveBeenCalledWith('/export/audit-package', expect.anything())
    expect(saveBlob).not.toHaveBeenCalled()
  })
})
