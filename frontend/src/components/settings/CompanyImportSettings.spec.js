import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import CompanyImportSettings from './CompanyImportSettings.vue'
import { session } from '../../services/platform/session.js'
import { askConfirm } from '../../composables/useConfirm.ts'
import { openTenant } from '../../services/platform/authService.js'

vi.mock('../../composables/useConfirm.ts', () => ({ askConfirm: vi.fn() }))
vi.mock('../../services/platform/authService.js', () => ({ openTenant: vi.fn() }))

const NO_LEGAL = { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' }
const TERMS = { termsUrl: 'https://billery.example.com/agb', termsVersion: '2027-01' }
const DPA = { dpaUrl: 'https://billery.example.com/avv', dpaVersion: '1.1' }

/** A SaaS owner in a company, with the operator's contract documents. */
function saasOwner(legal = {}) {
  session.mode = 'saas'
  session.activeTenantId = 1
  session.memberships = [{ tenantId: 1, role: 'OWNER' }]
  session.legal = { ...NO_LEGAL, ...legal }
}

const report = { rows: { invoice: 12, customer: 3 }, missingFiles: 0, skippedColumns: [] }

/** Chooses a file in the input. */
async function choose(wrapper, content) {
  const input = wrapper.get('[data-testid="company-import-file"]')
  Object.defineProperty(input.element, 'files', { value: [new File([content], 'export.zip')], configurable: true })
  await input.trigger('change')
  await flushPromises()
}

afterEach(() => {
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
  session.legal = { ...NO_LEGAL }
  vi.clearAllMocks()
  vi.useRealTimers()
})

describe('CompanyImportSettings (#17, #76)', () => {
  it('takes an export over after the confirmation and reloads', async () => {
    vi.useFakeTimers()
    askConfirm.mockResolvedValue(true)
    const api = { importFile: vi.fn().mockResolvedValue(report) }
    const reload = vi.fn()
    const wrapper = mount(CompanyImportSettings, { props: { api, reload } })
    await choose(wrapper, 'PK\u0003\u0004 ein Export')
    expect(wrapper.find('[data-testid="company-import-password"]').exists()).toBe(false)
    await wrapper.get('[data-testid="company-import-button"]').trigger('click')
    await flushPromises()
    expect(api.importFile).toHaveBeenCalledWith(expect.any(File), '')
    expect(wrapper.get('[data-testid="company-import-done"]').text()).toContain('12 Dokumente')
    vi.advanceTimersByTime(1500)
    expect(reload).toHaveBeenCalledOnce()
  })

  it('asks for the password of an encrypted export', async () => {
    askConfirm.mockResolvedValue(true)
    const api = { importFile: vi.fn().mockResolvedValue(report) }
    const wrapper = mount(CompanyImportSettings, { props: { api, reload: vi.fn() } })
    await choose(wrapper, 'BLRYENC1 verschlüsselt')
    const button = wrapper.get('[data-testid="company-import-button"]')
    expect(button.element.disabled).toBe(true)
    await wrapper.get('[data-testid="company-import-password"]').setValue('geheim')
    await button.trigger('click')
    await flushPromises()
    expect(api.importFile).toHaveBeenCalledWith(expect.any(File), 'geheim')
  })

  it('changes nothing when the user declines, and reports a refusal', async () => {
    askConfirm.mockResolvedValue(false)
    const api = { importFile: vi.fn().mockRejectedValue(new Error('Die Firma enthält schon Daten.')) }
    const wrapper = mount(CompanyImportSettings, { props: { api, reload: vi.fn() } })
    await choose(wrapper, 'PK\u0003\u0004')
    await wrapper.get('[data-testid="company-import-button"]').trigger('click')
    await flushPromises()
    expect(api.importFile).not.toHaveBeenCalled()

    askConfirm.mockResolvedValue(true)
    await wrapper.get('[data-testid="company-import-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('Die Firma enthält schon Daten.')
  })

  it('is only offered to the owner in SaaS', () => {
    session.mode = 'saas'
    session.activeTenantId = 1
    session.memberships = [{ tenantId: 1, role: 'ACCOUNTANT' }]
    expect(mount(CompanyImportSettings).find('[data-testid="company-import"]').exists()).toBe(false)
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
    expect(mount(CompanyImportSettings).find('[data-testid="company-import"]').exists()).toBe(offered)
  })
})

describe('CompanyImportSettings creates a company in SaaS (#172)', () => {
  it('opens the company the import created in SaaS (#172)', async () => {
    vi.useFakeTimers()
    saasOwner()
    askConfirm.mockResolvedValue(true)
    const api = { importFile: vi.fn().mockResolvedValue({ ...report, tenantId: 9 }) }
    const reload = vi.fn()
    const wrapper = mount(CompanyImportSettings, { props: { api, reload } })
    await choose(wrapper, 'PK\u0003\u0004 ein Export')
    await wrapper.get('[data-testid="company-import-button"]').trigger('click')
    await flushPromises()
    vi.advanceTimersByTime(1500)
    await flushPromises()
    expect(openTenant).toHaveBeenCalledWith(9)
    expect(reload).not.toHaveBeenCalled()
  })

  it('asks for terms and AV-Vertrag when the operator configured both (#172)', async () => {
    vi.useFakeTimers()
    saasOwner({ ...TERMS, ...DPA })
    askConfirm.mockResolvedValue(true)
    const api = { importFile: vi.fn().mockResolvedValue({ ...report, tenantId: 9 }) }
    const wrapper = mount(CompanyImportSettings, { props: { api, reload: vi.fn() } })
    await choose(wrapper, 'PK\u0003\u0004 ein Export')
    expect(wrapper.find('[data-testid="company-import-accept-terms"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="company-import-accept-dpa"]').exists()).toBe(true)
    const button = wrapper.get('[data-testid="company-import-button"]')
    expect(button.element.disabled).toBe(true)
    await wrapper.get('[data-testid="company-import-accept-terms"]').setValue(true)
    expect(button.element.disabled).toBe(true)
    await wrapper.get('[data-testid="company-import-accept-dpa"]').setValue(true)
    await button.trigger('click')
    await flushPromises()
    expect(api.importFile).toHaveBeenCalledWith(expect.any(File), '', { termsVersion: '2027-01', dpaVersion: '1.1' })
  })

  it('asks only for the one document the operator configured (#172)', async () => {
    vi.useFakeTimers()
    askConfirm.mockResolvedValue(true)
    for (const [legal, shown, hidden, accepted] of [
      [TERMS, 'terms', 'dpa', { termsVersion: '2027-01' }],
      [DPA, 'dpa', 'terms', { dpaVersion: '1.1' }]
    ]) {
      saasOwner(legal)
      const api = { importFile: vi.fn().mockResolvedValue({ ...report, tenantId: 9 }) }
      const wrapper = mount(CompanyImportSettings, { props: { api, reload: vi.fn() } })
      await choose(wrapper, 'PK\u0003\u0004 ein Export')
      expect(wrapper.find(`[data-testid="company-import-accept-${hidden}"]`).exists()).toBe(false)
      expect(wrapper.find(`[data-testid="company-import-accept-${shown}"]`).exists()).toBe(true)
      expect(wrapper.get('[data-testid="company-import-button"]').element.disabled).toBe(true)
      await wrapper.get(`[data-testid="company-import-accept-${shown}"]`).setValue(true)
      await wrapper.get('[data-testid="company-import-button"]').trigger('click')
      await flushPromises()
      expect(api.importFile).toHaveBeenCalledOnce()
      const [, , sent] = api.importFile.mock.calls[0]
      expect(sent).toEqual(expect.objectContaining(accepted))
      expect(sent?.[hidden === 'terms' ? 'termsVersion' : 'dpaVersion']).toBeFalsy()
      wrapper.unmount()
    }
  })

  it('shows no consent without contract documents (#172)', async () => {
    saasOwner()
    askConfirm.mockResolvedValue(true)
    const api = { importFile: vi.fn().mockResolvedValue({ ...report, tenantId: 9 }) }
    const wrapper = mount(CompanyImportSettings, { props: { api, reload: vi.fn() } })
    await choose(wrapper, 'PK\u0003\u0004 ein Export')
    expect(wrapper.find('[data-testid="company-import-accept-terms"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="company-import-accept-dpa"]').exists()).toBe(false)
    await wrapper.get('[data-testid="company-import-button"]').trigger('click')
    await flushPromises()
    expect(api.importFile).toHaveBeenCalledOnce()
  })
})
