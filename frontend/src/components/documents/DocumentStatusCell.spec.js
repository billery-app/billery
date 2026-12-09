import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import DocumentStatusCell from './DocumentStatusCell.vue'
import { SENT } from '../../utils/documents/documentStatus.ts'

const invoice = { id: 1, documentTypeId: 1, documentStatusId: SENT, grossAmount: 119, paidAmount: 0 }

function mountCell(doc) {
  return mount(DocumentStatusCell, { props: { invoice: doc }, global: { stubs: { QuickPayButton: true } } })
}

describe('DocumentStatusCell', () => {
  it('shows the status and the dunning stage an invoice has reached', () => {
    const wrapper = mountCell({ ...invoice, dunning: { stage: 1, dueDate: '2026-12-13' } })
    expect(wrapper.find('.status').text()).toBe('Gesendet')
    expect(wrapper.find('[data-testid="dunning-badge"]').text()).toBe('1. Mahnung')
  })

  it('shows no badge for an invoice that was never dunned', () => {
    expect(mountCell(invoice).find('[data-testid="dunning-badge"]').exists()).toBe(false)
  })
})
