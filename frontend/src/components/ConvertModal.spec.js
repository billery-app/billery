import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ConvertModal from './ConvertModal.vue'

afterEach(() => {
  vi.useRealTimers()
})

/** Opens the modal the way the views do: mounted hidden, then shown for a source document. */
async function open(props = {}) {
  const wrapper = mount(ConvertModal, { props: { visible: false, source: null, targetType: 1, ...props } })
  await wrapper.setProps({ visible: true, source: props.source ?? { dueDate: '2026-12-31' } })
  return wrapper
}

describe('ConvertModal', () => {
  it('is titled by the conversion it performs', async () => {
    expect((await open({ targetType: 1 })).get('h2').text()).toBe('Angebot in Rechnung umwandeln')
    expect((await open({ targetType: 2 })).get('h2').text()).toBe('Kostenvoranschlag in Angebot umwandeln')
  })

  it('starts on today (the local day) and the due date of the source', async () => {
    vi.useFakeTimers()
    // 00:30 in Berlin is still the previous day in UTC: the invoice date must be the local one
    vi.setSystemTime(new Date(2026, 11, 5, 0, 30))
    const wrapper = await open({ source: { dueDate: '2026-12-20' } })
    const [invoiceDate, dueDate] = wrapper.findAll('input[type="date"]')
    expect(invoiceDate.element.value).toBe('2026-12-05')
    expect(dueDate.element.value).toBe('2026-12-20')
  })

  it('converts with the chosen dates and closes', async () => {
    const wrapper = await open()
    const [invoiceDate, dueDate] = wrapper.findAll('input[type="date"]')
    await invoiceDate.setValue('2026-12-01')
    await dueDate.setValue('2026-12-15')
    await wrapper.get('[data-tour="convert-confirm"]').trigger('click')
    expect(wrapper.emitted('convert')).toEqual([[{ invoiceDate: '2026-12-01', dueDate: '2026-12-15' }]])
    expect(wrapper.emitted('update:visible')).toEqual([[false]])
  })

  it('refuses a due date before the invoice date and stays open', async () => {
    const wrapper = await open()
    const [invoiceDate, dueDate] = wrapper.findAll('input[type="date"]')
    await invoiceDate.setValue('2026-12-10')
    await dueDate.setValue('2026-12-01')
    await wrapper.get('[data-tour="convert-confirm"]').trigger('click')
    expect(wrapper.get('.error-msg').text()).toBe('Das Fälligkeitsdatum kann nicht vor dem Rechnungsdatum liegen.')
    expect(wrapper.emitted('convert')).toBeUndefined()
    expect(wrapper.emitted('update:visible')).toBeUndefined()
  })

  it('cancels without converting, by the button and by a click beside the panel', async () => {
    const wrapper = await open()
    await wrapper.get('.btn-secondary').trigger('click')
    await wrapper.get('.modal-backdrop').trigger('click')
    expect(wrapper.emitted('convert')).toBeUndefined()
    expect(wrapper.emitted('update:visible')).toEqual([[false], [false]])
  })
})
