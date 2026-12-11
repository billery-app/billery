import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DatevLinkPage from './DatevLinkPage.vue'

vi.mock('../utils/saveDownload.ts', () => ({ saveBlob: vi.fn() }))
const { saveBlob } = await import('../utils/saveDownload.ts')

const INFO = {
  companyName: 'Muster & Söhne GmbH',
  expiresAt: '2026-03-15T10:00:00',
  periodFrom: '2026-01-01',
  periodTo: '2026-06-30',
  pinRequired: true
}

/** What the server answers about a link with PIN asked without it: nothing but that. */
const PIN_ONLY = { pinRequired: true }

function refusal(message: string, status: number) {
  return Object.assign(new Error(message), { status })
}

async function mountPage(api: Record<string, unknown>) {
  const wrapper = mount(DatevLinkPage, { props: { api: api as never, token: 'secret-token' } })
  await flushPromises()
  return wrapper
}

async function fillNumbers(wrapper: Awaited<ReturnType<typeof mountPage>>) {
  await wrapper.find('[data-testid="link-consultant"]').setValue('29098')
  await wrapper.find('[data-testid="link-client"]').setValue('55003')
}

describe('DatevLinkPage', () => {
  it('asks for the PIN first and shows nothing else, then the form and the download with that PIN', async () => {
    const info = vi.fn().mockImplementation(async (_token: string, pin?: string) => (pin ? INFO : PIN_ONLY))
    const api = { info, export: vi.fn().mockResolvedValue(new Blob(['PK'])) }
    const wrapper = await mountPage(api)

    expect(wrapper.find('[data-testid="link-pin-step"]').exists()).toBe(true)
    expect(wrapper.text()).not.toContain('Muster')
    expect(wrapper.find('[data-testid="link-consultant"]').exists()).toBe(false)

    await wrapper.find('[data-testid="link-pin"]').setValue('042317')
    await wrapper.find('[data-testid="link-pin-step"]').trigger('submit')
    await flushPromises()

    expect(info).toHaveBeenLastCalledWith('secret-token', '042317')
    expect(wrapper.find('[data-testid="datev-link-company"]').text()).toBe('Muster & Söhne GmbH')
    expect(wrapper.find('[data-testid="link-pin"]').exists()).toBe(false)
    await fillNumbers(wrapper)
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    const [token, request] = api.export.mock.calls[0]
    expect(token).toBe('secret-token')
    expect(request).toMatchObject({
      pin: '042317',
      from: '2026-01-01',
      to: '2026-06-30',
      settings: { consultantNumber: 29098, clientNumber: 55003, chartOfAccounts: 'SKR03', revenueStandard19: '8400', bankAccount: '1200' }
    })
    expect(vi.mocked(saveBlob).mock.calls[0][1]).toBe('DATEV-Export_2026-01-01_2026-06-30.zip')
  })

  it('stays at the PIN after a wrong one and ends the page once the link is locked', async () => {
    const info = vi.fn()
      .mockResolvedValueOnce(PIN_ONLY)
      .mockRejectedValueOnce(refusal('Die PIN ist falsch. Nach 4 weiteren falschen Versuchen wird der Link gesperrt.', 403))
      .mockRejectedValueOnce(refusal('Dieser Link wurde nach zu vielen falschen PINs gesperrt.', 410))
    const wrapper = await mountPage({ info, export: vi.fn() })

    await wrapper.find('[data-testid="link-pin"]').setValue('000000')
    await wrapper.find('[data-testid="link-pin-step"]').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[role="alert"]').text()).toContain('PIN ist falsch')
    expect(wrapper.text()).not.toContain('Muster')
    expect(wrapper.find('[data-testid="link-pin-step"]').exists()).toBe(true)

    await wrapper.find('[data-testid="link-pin-step"]').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-testid="link-pin-step"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="datev-link-error"]').text()).toContain('gesperrt')
  })

  it('goes straight to the form for a link without PIN', async () => {
    const wrapper = await mountPage({ info: vi.fn().mockResolvedValue({ ...INFO, pinRequired: false }), export: vi.fn() })

    expect(wrapper.find('[data-testid="link-pin-step"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="link-consultant"]').exists()).toBe(true)
  })

  it('shows only the message for a link that is gone', async () => {
    const wrapper = await mountPage({ info: vi.fn().mockRejectedValue(refusal('Dieser Link ist ungültig, abgelaufen oder wurde widerrufen.', 404)), export: vi.fn() })

    expect(wrapper.find('[data-testid="datev-link-error"]').text()).toContain('ungültig')
    expect(wrapper.find('form').exists()).toBe(false)
  })
})
