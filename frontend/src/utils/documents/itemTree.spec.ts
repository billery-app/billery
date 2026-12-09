// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, expect, it } from 'vitest'
import { addChildItem, insertItemAfter, numberOrText, removeItemAt, setItemField, type TreeItem } from './itemTree.ts'

describe('itemTree', () => {
  it('sets a field of a line', () => {
    const item: TreeItem = { itemName: 'Alt' }
    setItemField(item, 'itemName', 'Neu')
    expect(item.itemName).toBe('Neu')
  })

  it('appends a sub-item with its key and its parent id, creating the list on first use', () => {
    const parent: TreeItem = { id: 7 }
    addChildItem(parent, { itemName: 'Kleber' }, 'k1')
    addChildItem(parent, { itemName: 'Fugen' }, 'k2')
    expect(parent.children).toEqual([
      { itemName: 'Kleber', _key: 'k1', parentItemId: 7 },
      { itemName: 'Fugen', _key: 'k2', parentItemId: 7 }
    ])
    const unsaved: TreeItem = {}
    addChildItem(unsaved, {}, 'k3')
    expect(unsaved.children?.[0].parentItemId).toBeNull()
  })

  it('inserts after a line and removes a line', () => {
    const lines = ['a', 'b', 'c']
    insertItemAfter(lines, 0, 'x')
    expect(lines).toEqual(['a', 'x', 'b', 'c'])
    removeItemAt(lines, 2)
    expect(lines).toEqual(['a', 'x', 'c'])
  })

  it.each([
    ['2', 2],
    ['1.5', 1.5],
    ['', ''],
    ['abc', 'abc']
  ])('reads %j like v-model.number: %j', (text, expected) => {
    expect(numberOrText(text)).toBe(expected)
  })
})
