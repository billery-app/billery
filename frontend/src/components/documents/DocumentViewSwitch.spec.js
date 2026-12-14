import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import DocumentViewModal from './DocumentViewModal.vue'
import api from '../../services/api/invoiceService.js'
import { downloadBlob } from '../../utils/fileValidation.ts'

vi.mock('../../utils/fileValidation.ts', async original => ({
  ...await original(), downloadBlob: vi.fn()
}))

const invoice = id => ({ data: {
  id, invoiceNumber: 'RE-' + id, documentTypeId: 1, documentStatusId: 2,
  customerName: 'Kunde ' + id, grossAmount: 119, paidAmount: 0, items: [], vatGroups: []
} })

describe('switching documents while requests are in flight', () => {
  let wrapper
  beforeEach(() => {
    vi.spyOn(api, 'getInvoice').mockImplementation(async id => invoice(id))
    vi.spyOn(api, 'getHistory').mockResolvedValue({ data: [] })
    vi.spyOn(api, 'getPayments').mockResolvedValue({ data: [] })
    vi.spyOn(api, 'recordPayment').mockResolvedValue({})
    wrapper = mount(DocumentViewModal, {
      props: { visible: false, invoiceId: null },
      global: { stubs: { DunningSection: true, teleport: true } }
    })
  })
  afterEach(() => {
    wrapper.unmount()
    vi.restoreAllMocks()
    vi.clearAllMocks()
  })

  async function open(id) {
    await wrapper.setProps({ visible: true, invoiceId: id })
    await flushPromises()
  }

  it('loads one set of details per opening', async () => {
    await open(1)
    expect(api.getInvoice).toHaveBeenCalledTimes(1)
    expect(api.getHistory).toHaveBeenCalledTimes(1)
    expect(api.getPayments).toHaveBeenCalledTimes(1)
  })

  it('keeps the typed payment on the selected invoice when the first response arrives late', async () => {
    const first = Promise.withResolvers()
    api.getInvoice.mockImplementation(async id => id === 1 ? first.promise : invoice(id))
    await open(1)
    await wrapper.setProps({ visible: false })
    await open(2)
    await wrapper.get('[data-tour="doc-action-payment"]').trigger('click')
    await wrapper.get('#payment-amount').setValue('12.50')
    first.resolve(invoice(1))
    await flushPromises()
    expect(wrapper.get('.modal-header').text()).toContain('RE-2')
    await wrapper.get('.payment-form .btn-primary').trigger('click')
    await flushPromises()
    expect(api.recordPayment).toHaveBeenCalledExactlyOnceWith(2, expect.objectContaining({ amount: 12.5 }))
  })

  it('discards late payment rows and a late error after closing and reopening the same ID', async () => {
    const old = Promise.withResolvers()
    api.getPayments.mockReturnValueOnce(old.promise)
    await open(1)
    await wrapper.setProps({ visible: false })
    await open(1)
    old.resolve({ data: [{ id: 5, amount: 9, reference: 'Old reference' }] })
    await flushPromises()
    expect(wrapper.text()).not.toContain('Old reference')
    const stale = Promise.withResolvers()
    api.getInvoice.mockReturnValueOnce(stale.promise)
    await open(2)
    await open(3)
    stale.reject(new Error('old error'))
    await flushPromises()
    expect(wrapper.text()).not.toContain('old error')
    expect(wrapper.get('.invoice-content').text()).toContain('Kunde 3')
  })

  it.each([
    ['downloadInvoicePdf', 'pdf-download', 'Rechnung_RE-1.pdf'],
    ['downloadXRechnung', 'xrechnung-download', 'XRechnung_RE-1.xml']
  ])('keeps the original filename for %s', async (method, selector, name) => {
    const download = Promise.withResolvers()
    vi.spyOn(api, method).mockReturnValue(download.promise)
    await open(1)
    await wrapper.get('[data-testid="' + selector + '"]').trigger('click')
    await open(2)
    download.resolve({ data: 'file' })
    await flushPromises()
    expect(api[method]).toHaveBeenCalledWith(1)
    expect(downloadBlob).toHaveBeenCalledWith(expect.any(Blob), name)
  })
})
