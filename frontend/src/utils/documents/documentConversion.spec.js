// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect, vi, beforeEach } from 'vitest'

vi.mock('../../services/api/invoiceService.js', () => ({
  default: { convertDocument: vi.fn(), createInvoice: vi.fn(), updateInvoiceStatus: vi.fn() }
}))

import invoiceAPI from '../../services/api/invoiceService.js'
import { convertDocument } from './documentConversion.ts'

describe('convertDocument', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    invoiceAPI.convertDocument.mockResolvedValue({ data: { id: 42, taxTreatment: 'REVERSE_CHARGE' } })
  })

  it('converts in one server step with the chosen dates and returns the draft', async () => {
    const created = await convertDocument({ id: 7 }, { invoiceDate: '2026-10-16', dueDate: '2026-10-30' })

    expect(created).toEqual({ id: 42, taxTreatment: 'REVERSE_CHARGE' })
    expect(invoiceAPI.convertDocument).toHaveBeenCalledWith(7, { invoiceDate: '2026-10-16', dueDate: '2026-10-30' })
  })

  it('sends no due date as null and never creates or changes documents itself', async () => {
    await convertDocument({ id: 7 }, { invoiceDate: '2026-10-16', dueDate: '' })

    expect(invoiceAPI.convertDocument).toHaveBeenCalledWith(7, { invoiceDate: '2026-10-16', dueDate: null })
    expect(invoiceAPI.createInvoice).not.toHaveBeenCalled()
    expect(invoiceAPI.updateInvoiceStatus).not.toHaveBeenCalled()
  })

  it('refuses a source without id before calling the server', async () => {
    await expect(convertDocument({}, { invoiceDate: '2026-10-16', dueDate: '' })).rejects.toThrow()
    expect(invoiceAPI.convertDocument).not.toHaveBeenCalled()
  })
})
