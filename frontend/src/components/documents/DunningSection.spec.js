import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DunningSection from './DunningSection.vue'
import { SENT } from '../../utils/documents/documentStatus.ts'
import { localToday } from '../../utils/dates.ts'
import { session } from '../../services/platform/session.js'

vi.mock('../../services/api/invoiceService.js', () => ({
  default: { downloadInvoicePdf: vi.fn() }
}))
vi.mock('../../services/api/mailService.js', () => ({
  default: { draft: vi.fn().mockResolvedValue({ accounts: [], to: '', subject: '', text: '' }) },
  splitAddresses: () => []
}))

const PAST = '2020-01-15'
const overdue = { id: 5, invoiceNumber: 'RE-2026-005', documentTypeId: 1, documentStatusId: SENT, dueDate: PAST, grossAmount: 119, paidAmount: 0 }
const reminder = { id: 9, invoiceId: 5, stage: 0, dunningDate: '2026-12-01', dueDate: '2026-12-08', openAmount: 119, fee: 0, previousFees: 0, totalAmount: 119, lastSentAt: null }

const settings = [0, 1, 2].map(stage => ({ stage, fee: stage * 5, days: 7, text: `Text ${stage}` }))

function api(list) {
  return {
    list: vi.fn().mockResolvedValue(list),
    create: vi.fn().mockResolvedValue({ ...reminder, id: 10, stage: 1 }),
    settings: vi.fn().mockResolvedValue(settings)
  }
}

async function mountSection(invoice, service) {
  const wrapper = mount(DunningSection, {
    props: { invoice, api: service },
    global: { stubs: { VariableTextInput: true, SendMailModal: true, 'router-link': true } }
  })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  vi.clearAllMocks()
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
})

describe('DunningSection', () => {
  it('lists the dunnings with stage, amounts and whether they were sent', async () => {
    const service = api([reminder, { ...reminder, id: 11, stage: 1, fee: 5, previousFees: 2.5, totalAmount: 126.5, lastSentAt: '2026-12-02T10:00:00' }])
    const wrapper = await mountSection(overdue, service)

    expect(service.list).toHaveBeenCalledWith(5)
    expect(wrapper.find('[data-testid="dunning-row-0"]').text()).toContain('Zahlungserinnerung')
    expect(wrapper.find('[data-testid="dunning-row-0"]').text()).toContain('Noch nicht versendet')
    expect(wrapper.find('[data-testid="dunning-row-1"]').text()).toContain('126,50')
    expect(wrapper.find('[data-testid="dunning-breakdown-1"]').text()).toMatch(/2,50\s€ bisherige Gebühren/)
    expect(wrapper.find('[data-testid="dunning-breakdown-0"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="dunning-open-create"]').exists()).toBe(true)
  })

  it('offers no new dunning once the last stage is reached or the invoice is not overdue', async () => {
    const last = await mountSection(overdue, api([{ ...reminder, stage: 2 }]))
    expect(last.find('[data-testid="dunning-open-create"]').exists()).toBe(false)

    const notDue = await mountSection({ ...overdue, dueDate: '2999-01-01' }, api([]))
    expect(notDue.find('[data-testid="dunning-section"]').exists()).toBe(false)
  })

  it('creates the next stage from the defaults and reports the change', async () => {
    const service = api([reminder])
    const wrapper = await mountSection(overdue, service)

    await wrapper.find('[data-testid="dunning-open-create"]').trigger('click')
    await flushPromises()
    const stages = wrapper.findAll('[data-testid="dunning-stage"] option').map(o => o.text())
    expect(stages).toEqual(['1. Mahnung', '2. Mahnung'])
    expect(wrapper.find('[data-testid="dunning-fee"]').element.value).toBe('5')
    await wrapper.find('[data-testid="create-dunning"] form').trigger('submit')
    await flushPromises()

    const [invoiceId, request] = service.create.mock.calls[0]
    expect(invoiceId).toBe(5)
    expect(request.stage).toBe(1)
    expect(request.fee).toBe(5)
    expect(request.text).toBe('Text 1')
    expect(request.dueDate > localToday()).toBe(true)
    expect(service.list).toHaveBeenCalledTimes(2)
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['BOOKKEEPER', true],
    ['ACCOUNTANT', false],
    ['READER', false]
  ])('offers SaaS %s a new dunning only when the role may write (%s)', async (role, writes) => {
    session.mode = 'saas'
    session.memberships = [{ tenantId: 1, tenantName: 'Eins', role }]
    session.activeTenantId = 1
    const wrapper = await mountSection(overdue, api([reminder]))

    expect(wrapper.find('[data-testid="dunning-row-0"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="dunning-open-create"]').exists()).toBe(writes)
  })
})
