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

describe('InvoiceItemRow sub-item picker and suggestions (#39)', () => {
  const KEY = /^item-\d+-\d+$/
  const TAB = { articles: 0, services: 1, custom: 2 }

  const openPicker = wrapper => wrapper.get('.row-actions > .btn-secondary').trigger('click')
  const openTab = (wrapper, tab) => wrapper.findAll('.child-picker-tabs .tab')[TAB[tab]].trigger('click')
  const activeTab = wrapper => wrapper.findAll('.child-picker-tabs .tab').map(tab => tab.classes('active')).indexOf(true)
  const select = (wrapper, id) => wrapper.get('.child-picker select').setValue(id)
  const add = wrapper => wrapper.get('.child-picker .btn-primary').trigger('click')

  /** Looks at both catalog tabs of the open picker. */
  async function expectNothingChosen(wrapper) {
    for (const tab of ['articles', 'services']) {
      await openTab(wrapper, tab)
      expect(wrapper.get('.child-picker select').element.value).toBe('')
      expect(wrapper.find('.child-preview').exists()).toBe(false)
    }
  }

  it('opens on the free-text tab, with nothing chosen on the catalog tabs', async () => {
    const { wrapper } = mountRow()
    expect(wrapper.find('.child-picker').exists()).toBe(false)
    await openPicker(wrapper)
    expect(activeTab(wrapper)).toBe(TAB.custom)
    expect(wrapper.find('.row-actions > .btn-secondary').exists()).toBe(false)
    await expectNothingChosen(wrapper)
  })

  it('gives a free-text sub-item its defaults and the VAT rate of its line', async () => {
    const { wrapper, item } = mountRow({ parentArray: [line({ taxRate: 7 })] })
    await openPicker(wrapper)
    await add(wrapper)
    expect(item.children).toEqual([{
      _key: expect.stringMatching(KEY), parentItemId: 11, itemType: 'custom', itemId: 0, itemName: '', itemDescription: '',
      quantity: 1, unitPrice: 0, unit: '', taxRate: 7, totalPrice: 0
    }])

    const bare = mountRow({ parentArray: [line({ id: undefined, taxRate: null, children: undefined })] })
    await openPicker(bare.wrapper)
    await add(bare.wrapper)
    expect(bare.item.children).toHaveLength(1)
    expect(bare.item.children[0]).toMatchObject({ parentItemId: null, taxRate: 19 })
  })

  it('takes the values of the chosen article and service over into the sub-item', async () => {
    const { wrapper, item } = mountRow()
    await openPicker(wrapper)
    await openTab(wrapper, 'articles')
    await select(wrapper, 1)
    expect(wrapper.get('.child-preview > span').text()).toBe('Fliesenkleber — Sack 25 kg')
    await add(wrapper)
    await openPicker(wrapper)
    await openTab(wrapper, 'services')
    await select(wrapper, 5)
    expect(wrapper.get('.child-preview > span').text()).toBe('Fliesen verlegen — je m²')
    await add(wrapper)
    const common = { _key: expect.stringMatching(KEY), parentItemId: 11, quantity: 1, taxRate: 19, totalPrice: 0 }
    expect(item.children).toEqual([
      { ...common, itemType: 'article', itemId: 1, itemName: 'Fliesenkleber', itemDescription: 'Sack 25 kg', unitPrice: 19.9, unit: 'Sack' },
      { ...common, itemType: 'service', itemId: 5, itemName: 'Fliesen verlegen', itemDescription: 'je m²', unitPrice: 45, unit: 'm²' }
    ])
    expect(new Set(item.children.map(child => child._key)).size).toBe(2)
  })

  it('falls back to the usual unit and VAT rate for a catalog entry without them, and keeps a rate of 0', async () => {
    const { wrapper, item } = mountRow({
      articles: [{ id: 2, name: 'A', salesPrice: 3 }, { id: 3, name: 'Null', salesPrice: 1, taxRate: 0 }],
      services: [{ id: 6, name: 'S', hourlyRate: 4, unit: '' }]
    })
    for (const [tab, id] of [['articles', 2], ['articles', 3], ['services', 6]]) {
      await openPicker(wrapper)
      await openTab(wrapper, tab)
      await select(wrapper, id)
      await add(wrapper)
    }
    expect(item.children.map(({ unit, taxRate, unitPrice }) => ({ unit, taxRate, unitPrice }))).toEqual([
      { unit: 'Stk', taxRate: 19, unitPrice: 3 },
      { unit: 'Stk', taxRate: 0, unitPrice: 1 },
      { unit: 'Std', taxRate: 19, unitPrice: 4 }
    ])
  })

  it('keeps the catalog choices after a free-text sub-item', async () => {
    const { wrapper } = mountRow()
    await openPicker(wrapper)
    await openTab(wrapper, 'articles')
    await select(wrapper, 1)
    await openTab(wrapper, 'services')
    await select(wrapper, 5)
    await openTab(wrapper, 'custom')
    await add(wrapper)
    expect(wrapper.find('.child-picker').exists()).toBe(false)

    await openPicker(wrapper)
    expect(activeTab(wrapper)).toBe(TAB.custom)
    await openTab(wrapper, 'articles')
    expect(wrapper.get('.child-picker select').element.value).toBe('1')
    expect(wrapper.get('.child-preview > span').text()).toContain('Fliesenkleber')
    await openTab(wrapper, 'services')
    expect(wrapper.get('.child-picker select').element.value).toBe('5')
    expect(wrapper.get('.child-preview > span').text()).toContain('Fliesen verlegen')
  })

  it.each([
    ['closing', wrapper => wrapper.get('.child-picker-close').trigger('click'), 0],
    ['adding the chosen entry', add, 1]
  ])('forgets both choices but keeps the tab after %s', async (_how, leave, added) => {
    const { wrapper, item } = mountRow()
    await openPicker(wrapper)
    await openTab(wrapper, 'services')
    await select(wrapper, 5)
    await openTab(wrapper, 'articles')
    await select(wrapper, 1)
    await leave(wrapper)
    expect(wrapper.find('.child-picker').exists()).toBe(false)
    expect(item.children).toHaveLength(added)

    await openPicker(wrapper)
    expect(activeTab(wrapper)).toBe(TAB.articles)
    await expectNothingChosen(wrapper)
  })

  it('removes the preview when the choice is taken back', async () => {
    const { wrapper } = mountRow()
    await openPicker(wrapper)
    await openTab(wrapper, 'articles')
    await select(wrapper, 1)
    await select(wrapper, '')
    expect(wrapper.find('.child-preview').exists()).toBe(false)
  })

  it('lists linked entries first in a group of their own, until they are dismissed', async () => {
    const articles = [{ id: 9, name: 'Silikon', salesPrice: 5 }, ...ARTICLES]
    const { wrapper } = mountRow({ articles })
    await openPicker(wrapper)
    await openTab(wrapper, 'articles')
    const groups = () => wrapper.findAll('.child-picker optgroup').map(group => group.findAll('option').map(option => option.element.value))
    expect(groups()).toEqual([['1'], ['9']])
    await wrapper.setProps({ dismissedSuggestions: ['article:1'] })
    expect(groups()).toEqual([])
    expect(wrapper.findAll('.child-picker option').map(option => option.element.value)).toEqual(['', '9', '1'])
  })

  it('passes the exact key of a dismissed suggestion up from the line and from a nested one', async () => {
    const own = mountRow()
    await own.wrapper.get('[data-testid="suggestion-dismiss"]').trigger('click')
    expect(own.wrapper.emitted('dismiss-suggestion')).toEqual([['article:1']])

    const deep = line({ _key: 'c2', id: 13, itemType: 'article', itemId: 1 })
    const middle = line({ _key: 'c1', id: 12, itemType: 'custom', itemId: 0, children: [deep] })
    const nested = mountRow({ maxDepth: 3, parentArray: [line({ itemType: 'custom', itemId: 0, children: [middle] })] })
    await nested.wrapper.get('.children .children [data-testid="suggestion-dismiss"]').trigger('click')
    expect(nested.wrapper.emitted('dismiss-suggestion')).toEqual([['service:5']])
    await nested.wrapper.setProps({ dismissedSuggestions: ['service:5'] })
    expect(nested.wrapper.find('[data-testid="item-suggestions"]').exists()).toBe(false)
  })

  it('gives an adopted suggestion its price as total and its place in the tree', async () => {
    const values = { _key: expect.stringMatching(KEY), itemType: 'article', itemId: 1, itemName: 'Fliesenkleber', itemDescription: 'Sack 25 kg', quantity: 1, unitPrice: 19.9, unit: 'Sack', taxRate: 19, totalPrice: 19.9, children: [] }
    const { wrapper, item } = mountRow()
    await wrapper.get('[data-testid="suggestion-add-sub"]').trigger('click')
    expect(item.children).toEqual([{ ...values, parentItemId: 11 }])

    const sibling = mountRow({ parentArray: [line({ parentItemId: 4 }), line({ _key: 'l2', itemType: 'custom', itemId: 0 })] })
    await sibling.wrapper.get('[data-testid="suggestion-add"]').trigger('click')
    expect(sibling.parentArray.map(l => l.itemName)).toEqual(['Fliesen verlegen', 'Fliesenkleber', 'Fliesen verlegen'])
    expect(sibling.parentArray[1]).toEqual({ ...values, parentItemId: 4 })
  })
})
