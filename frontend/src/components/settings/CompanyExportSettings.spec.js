import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import CompanyExportSettings from './CompanyExportSettings.vue'
import { session } from '../../services/platform/session.js'
import { saveBlob } from '../../utils/saveDownload.ts'

vi.mock('../../utils/saveDownload.ts', () => ({ saveBlob: vi.fn() }))

/** A ZIP that ends with its end-of-central-directory record (an empty archive). */
const completeZip = () => new Blob([new Uint8Array([0x50, 0x4b, 0x05, 0x06, ...new Array(18).fill(0)])])

afterEach(() => {
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
  delete window.__TAURI__
  vi.clearAllMocks()
})

describe('CompanyExportSettings (#17, #76)', () => {
  it('downloads the complete export', async () => {
    const api = { download: vi.fn().mockResolvedValue(completeZip()), toFolder: vi.fn() }
    const wrapper = mount(CompanyExportSettings, { props: { api } })
    await wrapper.get('[data-testid="company-export-button"]').trigger('click')
    await flushPromises()
    expect(saveBlob).toHaveBeenCalledOnce()
    expect(saveBlob.mock.calls[0][1]).toMatch(/^Billery-Firmenexport_\d{4}-\d{2}-\d{2}\.zip$/)
  })

  it('never saves an export that broke off on the way', async () => {
    const api = { download: vi.fn().mockResolvedValue(new Blob(['PK cut off'])), toFolder: vi.fn() }
    const wrapper = mount(CompanyExportSettings, { props: { api } })
    await wrapper.get('[data-testid="company-export-button"]').trigger('click')
    await flushPromises()
    expect(saveBlob).not.toHaveBeenCalled()
    expect(wrapper.get('[role="alert"]').text()).toContain('abgebrochen')
  })

  it('reports a refusal (another export running)', async () => {
    const api = { download: vi.fn().mockRejectedValue(new Error('Es läuft bereits ein Export.')), toFolder: vi.fn() }
    const wrapper = mount(CompanyExportSettings, { props: { api } })
    await wrapper.get('[data-testid="company-export-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('Es läuft bereits ein Export.')
  })

  it('writes into a folder in the desktop app', async () => {
    window.__TAURI__ = { dialog: { open: vi.fn().mockResolvedValue('/home/erika/Sicherungen') }, opener: { revealItemInDir: vi.fn() } }
    const api = { download: vi.fn(), toFolder: vi.fn().mockResolvedValue('/home/erika/Sicherungen/Billery-Firmenexport.zip') }
    const wrapper = mount(CompanyExportSettings, { props: { api } })
    await wrapper.get('[data-testid="company-export-button"]').trigger('click')
    await flushPromises()
    expect(api.toFolder).toHaveBeenCalledWith('/home/erika/Sicherungen', '')
    expect(api.download).not.toHaveBeenCalled()
    expect(wrapper.get('[data-testid="company-export-saved"]').text()).toContain('Billery-Firmenexport.zip')
  })

  it('encrypts with a confirmed password and names the file accordingly', async () => {
    const api = { download: vi.fn().mockResolvedValue(new Blob(['BLRYENC1...'])), toFolder: vi.fn() }
    const wrapper = mount(CompanyExportSettings, { props: { api } })
    await wrapper.get('[data-testid="company-export-password"]').setValue('geheim')
    await wrapper.get('[data-testid="company-export-repeat"]').setValue('geheimer')
    await wrapper.get('[data-testid="company-export-button"]').trigger('click')
    expect(wrapper.get('[role="alert"]').text()).toBe('Die Passwörter stimmen nicht überein.')
    expect(api.download).not.toHaveBeenCalled()

    await wrapper.get('[data-testid="company-export-repeat"]').setValue('geheim')
    await wrapper.get('[data-testid="company-export-button"]').trigger('click')
    await flushPromises()
    expect(api.download).toHaveBeenCalledWith('geheim')
    expect(saveBlob.mock.calls[0][1]).toMatch(/\.zip\.enc$/)
  })

  it('is only offered to the owner in SaaS', () => {
    session.mode = 'saas'
    session.activeTenantId = 1
    session.memberships = [{ tenantId: 1, role: 'ADMIN' }]
    expect(mount(CompanyExportSettings).find('[data-testid="company-export"]').exists()).toBe(false)
    session.memberships = [{ tenantId: 1, role: 'OWNER' }]
    expect(mount(CompanyExportSettings).find('[data-testid="company-export"]').exists()).toBe(true)
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', false],
    ['BOOKKEEPER', false],
    ['ACCOUNTANT', false],
    ['READER', false]
  ])('is offered to SaaS %s only when the role owns the company (%s)', (role, offered) => {
    session.mode = 'saas'
    session.activeTenantId = 1
    session.memberships = [{ tenantId: 1, role }]
    expect(mount(CompanyExportSettings).find('[data-testid="company-export"]').exists()).toBe(offered)
  })
})
