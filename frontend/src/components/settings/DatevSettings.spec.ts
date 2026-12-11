import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DatevSettings from './DatevSettings.vue'
import DatevExport from './DatevExport.vue'
import { dismissToast, toasts } from '../../composables/useToast.ts'
import type { DatevSettingsDto } from '../../api/types.js'

vi.mock('../../utils/saveDownload.ts', () => ({ saveBlob: vi.fn() }))
const { saveBlob } = await import('../../utils/saveDownload.ts')

const STORED: DatevSettingsDto = {
  fiscalYearStartMonth: 1,
  accountLength: 4,
  chartOfAccounts: 'SKR03',
  revenueStandard19: '8400',
  revenueStandard7: '8300',
  revenueReverseCharge: '8337',
  revenueTaxExempt: '8100',
  revenueSmallBusiness: '8192',
  bankAccount: '1200'
}

function service(overrides: Record<string, unknown> = {}) {
  return {
    settings: vi.fn().mockResolvedValue({ ...STORED }),
    saveSettings: vi.fn().mockImplementation(async (dto: DatevSettingsDto) => dto),
    export: vi.fn().mockResolvedValue(new Blob(['EXTF'])),
    exportToFolder: vi.fn(),
    ...overrides
  }
}

afterEach(() => {
  toasts.splice(0).forEach(toast => dismissToast(toast.id))
  vi.mocked(saveBlob).mockClear()
})

describe('DatevSettings', () => {
  it('saves consultant and client number with the suggested accounts', async () => {
    const api = service()
    const wrapper = mount(DatevSettings, { props: { api }, global: { stubs: { DatevExport: true, DatevShareLinks: true } } })
    await flushPromises()

    await wrapper.find('[data-testid="datev-consultant"]').setValue('29098')
    await wrapper.find('[data-testid="datev-client"]').setValue('55003')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(api.saveSettings.mock.calls[0][0]).toMatchObject({ consultantNumber: 29098, clientNumber: 55003, revenueStandard19: '8400' })
    expect(toasts[0].message).toBe('DATEV-Angaben gespeichert')
  })

  it('puts in the suggestions of the other chart when the chart changes', async () => {
    const wrapper = mount(DatevSettings, { props: { api: service() }, global: { stubs: { DatevExport: true, DatevShareLinks: true } } })
    await flushPromises()

    await wrapper.find('#datev-chart').setValue('SKR04')

    expect((wrapper.find('#datev-revenueStandard19').element as HTMLInputElement).value).toBe('4400')
    expect((wrapper.find('#datev-revenueSmallBusiness').element as HTMLInputElement).value).toBe('4184')
    expect((wrapper.find('#datev-bankAccount').element as HTMLInputElement).value).toBe('1800')
  })

  it('sends an empty number as missing and shows a refused save', async () => {
    const api = service({ saveSettings: vi.fn().mockRejectedValue(new Error('Die Beraternummer liegt zwischen 1001 und 9999999.')) })
    const wrapper = mount(DatevSettings, { props: { api }, global: { stubs: { DatevExport: true, DatevShareLinks: true } } })
    await flushPromises()

    await wrapper.find('[data-testid="datev-consultant"]').setValue('')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(api.saveSettings.mock.calls[0][0].consultantNumber).toBeUndefined()
    expect(wrapper.find('[role="alert"]').text()).toBe('Die Beraternummer liegt zwischen 1001 und 9999999.')
  })
})

describe('DatevExport', () => {
  it('saves the ZIP of the period under its name', async () => {
    const api = service()
    const wrapper = mount(DatevExport, { props: { api } })
    await wrapper.find('[data-testid="datev-from"]').setValue('2026-01-01')
    await wrapper.find('[data-testid="datev-to"]').setValue('2026-03-31')
    await wrapper.find('[data-testid="datev-export-button"]').trigger('click')
    await flushPromises()

    expect(api.export).toHaveBeenCalledWith('2026-01-01', '2026-03-31')
    expect(vi.mocked(saveBlob).mock.calls[0][1]).toBe('DATEV-Export_2026-01-01_2026-03-31.zip')
  })

  it('shows why the server refused', async () => {
    const api = service({ export: vi.fn().mockRejectedValue(new Error('Bitte zuerst Beraternummer und Mandantennummer eintragen.')) })
    const wrapper = mount(DatevExport, { props: { api } })
    await wrapper.find('[data-testid="datev-export-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[role="alert"]').text()).toContain('Bitte zuerst Beraternummer')
    expect(saveBlob).not.toHaveBeenCalled()
  })

  it('refuses a period that ends before it starts', async () => {
    const api = service()
    const wrapper = mount(DatevExport, { props: { api } })
    await wrapper.find('[data-testid="datev-from"]').setValue('2026-05-01')
    await wrapper.find('[data-testid="datev-to"]').setValue('2026-04-01')
    await wrapper.find('[data-testid="datev-export-button"]').trigger('click')

    expect(api.export).not.toHaveBeenCalled()
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)
  })
})
