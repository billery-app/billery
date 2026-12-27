import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import CompanyImportSettings from './CompanyImportSettings.vue'
import { session } from '../../services/platform/session.js'
import { askConfirm } from '../../composables/useConfirm.ts'

vi.mock('../../composables/useConfirm.ts', () => ({ askConfirm: vi.fn() }))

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
