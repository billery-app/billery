import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import VariablePicker from './VariablePicker.vue'
import { getChipLabel, getPickerGroups } from '../../utils/template/variableRegistry.ts'

const allVariables = () => getPickerGroups().flatMap(group => group.variables)
const items = wrapper => wrapper.findAll('.picker-item')
const activeLabel = wrapper => wrapper.get('.picker-item.active').text()

describe('VariablePicker', () => {
  it('lists every variable under its group, the first one active', () => {
    const wrapper = mount(VariablePicker)
    expect(items(wrapper)).toHaveLength(allVariables().length)
    expect(wrapper.findAll('.picker-group').map(group => group.text())).toEqual(getPickerGroups().map(group => group.label))
    expect(activeLabel(wrapper)).toBe(allVariables()[0].label)
  })

  it('finds a variable by its label (any case), its group or its name; nothing found says so', async () => {
    const wrapper = mount(VariablePicker)
    const search = wrapper.get('.picker-search')
    const label = getChipLabel('kunde')
    await search.setValue(label.toUpperCase())
    expect(items(wrapper).map(item => item.text())).toContain(label)

    await search.setValue('rechnungsnummer')
    expect(items(wrapper).map(item => item.text())).toContain(getChipLabel('rechnungsnummer'))

    const group = getPickerGroups()[0]
    await search.setValue(group.label)
    expect(items(wrapper).length).toBeGreaterThanOrEqual(group.variables.length)

    await search.setValue('gibt es nicht xyz')
    expect(items(wrapper)).toHaveLength(0)
    expect(wrapper.get('.picker-empty').text()).toBe('Kein Platzhalter gefunden.')
  })

  it('moves with the arrow keys within the list and picks with Enter', async () => {
    const wrapper = mount(VariablePicker)
    const variables = allVariables()
    await wrapper.trigger('keydown', { key: 'ArrowUp' })
    expect(activeLabel(wrapper)).toBe(variables[0].label) // not above the first
    await wrapper.trigger('keydown', { key: 'ArrowDown' })
    await wrapper.trigger('keydown', { key: 'ArrowDown' })
    expect(activeLabel(wrapper)).toBe(variables[2].label)
    await wrapper.trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('pick')).toEqual([[variables[2].name]])
  })

  it('starts at the top again when the search changes', async () => {
    const wrapper = mount(VariablePicker)
    await wrapper.trigger('keydown', { key: 'ArrowDown' })
    await wrapper.get('.picker-search').setValue('a')
    expect(wrapper.get('.picker-item.active').element).toBe(items(wrapper)[0].element)
  })

  it('picks with the mouse', async () => {
    const wrapper = mount(VariablePicker)
    await items(wrapper)[1].trigger('mousedown')
    expect(wrapper.emitted('pick')).toEqual([[allVariables()[1].name]])
  })

  it('closes on Escape without letting the key reach the dialog around it', async () => {
    const wrapper = mount(VariablePicker)
    const event = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })
    let reachedParent = false
    document.body.addEventListener('keydown', () => (reachedParent = true), { once: true })
    wrapper.element.dispatchEvent(event)
    expect(wrapper.emitted('close')).toHaveLength(1)
    expect(event.defaultPrevented).toBe(true)
    expect(reachedParent).toBe(false)
  })

  it('is dismissed when the focus leaves it, not when it moves inside', async () => {
    const wrapper = mount(VariablePicker, { attachTo: document.body })
    await wrapper.trigger('focusout', { relatedTarget: items(wrapper)[0].element })
    expect(wrapper.emitted('dismiss')).toBeUndefined()
    await wrapper.trigger('focusout', { relatedTarget: document.body })
    expect(wrapper.emitted('dismiss')).toHaveLength(1)
    wrapper.unmount()
  })

  it('shows the preview value next to a variable, shortened and on one line', () => {
    const long = 'Musterstraße 12\n12345   Beispielstadt, Hinterhaus links'
    const wrapper = mount(VariablePicker, { props: { values: { kunde: 'Anna Müller', firma: long, rechnungsnummer: '' } } })
    const sample = name =>
      wrapper.findAll('.picker-item').find(item => item.text().startsWith(getChipLabel(name)))?.find('.picker-sample')
    expect(sample('kunde').text()).toBe('Anna Müller')
    expect(sample('firma').text()).toBe('Musterstraße 12 12345 Beisp…') // 27 characters and the ellipsis
    expect(sample('rechnungsnummer').exists()).toBe(false)
  })
})
