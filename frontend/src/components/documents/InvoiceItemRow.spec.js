import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick, reactive } from 'vue'
import InvoiceItemRow from './InvoiceItemRow.vue'

/** Characterisation of the line-item row (#84): fields, sub-items, suggestions, removal, depth. */

const ARTICLES = [{ id: 1, name: 'Fliesenkleber', description: 'Sack 25 kg', salesPrice: 19.9, unit: 'Sack', taxRate: 19 }]
const SERVICES = [{ id: 5, name: 'Fliesen verlegen', description: 'je m²', hourlyRate: 45, unit: 'm²', taxRate: 19, articleId: 1 }]

function line(overrides = {}) {
  return { _key: 'l1', id: 11, itemType: 'service', itemId: 5, itemName: 'Fliesen verlegen', itemDescription: '', quantity: 2, unit: 'm²', unitPrice: 45, taxRate: 19, children: [], ...overrides }
}

function mountRow(props = {}) {
  // reactive like form.items of DocumentModal, which owns the tree
  const parentArray = reactive(props.parentArray || [props.item || line()])
  const item = props.item || parentArray[0]
  const wrapper = mount(InvoiceItemRow, {
    props: { item, parentArray, index: parentArray.indexOf(item), articles: ARTICLES, services: SERVICES, ...props }
  })
  return { wrapper, item, parentArray }
}

describe('InvoiceItemRow', () => {
  it('writes the edited fields into its line, numbers as numbers', async () => {
    const { wrapper, item } = mountRow()
    await wrapper.get('[data-testid="item-name"]').setValue('Bodenfliesen verlegen')
    const quantity = wrapper.get('[data-testid="item-quantity"]')
    await quantity.setValue('3,5')
    // a decimal quantity is valid input (Prüfbericht F4: step 1 made the form invalid); the
    // database keeps four decimals, a fifth is refused instead of rounded
    expect(quantity.element.checkValidity()).toBe(true)
    await quantity.setValue('0,00001')
    await quantity.trigger('blur')
    expect(quantity.element.checkValidity()).toBe(false)
    expect(quantity.attributes('aria-invalid')).toBe('true')
    await quantity.setValue('3,5')
    await quantity.trigger('blur')
    expect(quantity.element.checkValidity()).toBe(true)
    await wrapper.get('[data-testid="item-price"]').setValue('48')
    await wrapper.get('[data-testid="item-tax-rate"]').setValue(7)
    expect(item).toMatchObject({ itemName: 'Bodenfliesen verlegen', quantity: 3.5, unitPrice: 48, taxRate: 7 })
    expect(wrapper.get('.row-total').text()).toContain('168,00')
  })

  it('calculates in the quantity field: 3,5 × 4,2 becomes 14,7 on Enter', async () => {
    const { wrapper, item } = mountRow()
    const quantity = wrapper.get('[data-testid="item-quantity"]')
    await quantity.setValue('3,5 × 4,2')
    expect(item.quantity).toBe(2) // a calculation waits for Enter or leaving the field
    await quantity.trigger('keydown', { key: 'Enter' })
    expect(item.quantity).toBe(14.7)
    expect(quantity.element.value).toBe('14,7')
    await wrapper.get('[data-testid="item-price"]').setValue('2 * 10 + 5')
    await wrapper.get('[data-testid="item-price"]').trigger('blur')
    expect(item.unitPrice).toBe(25)
    expect(wrapper.get('.row-total').text()).toContain('367,50')
  })

  it('shows the line total the server stores, not a floating-point one (Prüfbericht F4)', () => {
    const { wrapper } = mountRow({ item: line({ quantity: 1.5, unitPrice: 1.45 }) })
    expect(wrapper.get('.row-total').text()).toContain('2,18')
  })

  it('shows a note line without price fields', () => {
    const { wrapper } = mountRow({ item: line({ itemType: 'custom', itemId: 0 }) })
    expect(wrapper.find('textarea').exists()).toBe(true)
    expect(wrapper.find('[data-testid="item-tax-rate"]').exists()).toBe(false)
    expect(wrapper.find('.row-total').exists()).toBe(false)
  })

  it('removes its line from the siblings', async () => {
    const other = line({ _key: 'l2', itemName: 'Anfahrt' })
    const { wrapper, parentArray } = mountRow({ parentArray: [line(), other] })
    await wrapper.get('.btn-danger').trigger('click')
    expect(parentArray).toEqual([other])
  })

  it('adds a free-text sub-item and an article sub-item through the picker', async () => {
    const { wrapper, item } = mountRow()
    await wrapper.get('.row-actions .btn-secondary').trigger('click')
    await wrapper.findAll('.child-picker-tabs .tab')[2].trigger('click')
    await wrapper.get('.child-picker .btn-primary').trigger('click')
    expect(item.children).toHaveLength(1)
    expect(item.children[0]).toMatchObject({ itemType: 'custom', parentItemId: 11, quantity: 1, unitPrice: 0 })

    await wrapper.get('.row-actions .btn-secondary').trigger('click')
    await wrapper.findAll('.child-picker-tabs .tab')[0].trigger('click')
    await wrapper.get('.child-picker select').setValue(1)
    await wrapper.get('.child-picker .btn-primary').trigger('click')
    expect(item.children[1]).toMatchObject({ itemType: 'article', itemId: 1, unitPrice: 19.9, unit: 'Sack', parentItemId: 11 })
    expect(wrapper.find('.child-picker').exists()).toBe(false)
  })

  it('takes over a suggested article as a line after it or as a sub-item, or dismisses it', async () => {
    const { wrapper, item, parentArray } = mountRow()
    expect(wrapper.findAll('[data-testid="item-suggestion"]')).toHaveLength(1)
    await wrapper.get('[data-testid="suggestion-add"]').trigger('click')
    expect(parentArray.map(l => l.itemName)).toEqual(['Fliesen verlegen', 'Fliesenkleber'])

    parentArray.splice(1, 1)
    await nextTick()
    await wrapper.get('[data-testid="suggestion-add-sub"]').trigger('click')
    expect(item.children.map(c => c.itemName)).toEqual(['Fliesenkleber'])

    const fresh = mountRow()
    await fresh.wrapper.get('[data-testid="suggestion-dismiss"]').trigger('click')
    expect(fresh.wrapper.emitted('dismiss-suggestion')).toHaveLength(1)
  })

  it('offers no further sub-items at the deepest level', () => {
    const { wrapper } = mountRow({ depth: 1, maxDepth: 2 })
    expect(wrapper.find('.row-actions .btn-secondary').exists()).toBe(false)
    expect(wrapper.find('.row-hint').exists()).toBe(true)
    expect(wrapper.find('[data-testid="suggestion-add-sub"]').exists()).toBe(false)
  })
})
