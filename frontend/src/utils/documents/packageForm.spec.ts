import { describe, expect, it } from 'vitest'
import { emptyLine, formToPackage, packageToForm } from './packageForm.ts'

describe('packageForm', () => {
  it('round-trips a stored package through the form', () => {
    const stored = {
      id: 4,
      name: 'Wasserhahn tauschen',
      description: null,
      lines: [{
        itemType: 'service', itemId: 7, quantity: '1.5000', unitPrice: null,
        children: [{ itemType: 'custom', note: 'inkl. Anfahrt', children: [] }]
      }, { itemType: 'article', itemId: 3, quantity: '2', unitPrice: '79.00', children: [] }]
    }
    const form = packageToForm(stored)
    expect(form.lines[0]).toMatchObject({ ref: 'service:7', quantity: 1.5, unitPrice: '' })
    expect(form.lines[0]?.children[0]).toMatchObject({ ref: 'custom', note: 'inkl. Anfahrt' })
    expect(formToPackage(form)).toEqual({
      id: 4,
      name: 'Wasserhahn tauschen',
      description: null,
      lines: [
        { itemType: 'service', itemId: 7, quantity: 1.5, unitPrice: null, children: [{ itemType: 'custom', note: 'inkl. Anfahrt', children: [] }] },
        { itemType: 'article', itemId: 3, quantity: 2, unitPrice: 79, children: [] }
      ]
    })
  })

  it('starts a new package with one empty line and drops lines without an entry', () => {
    const form = packageToForm()
    expect(form.lines).toHaveLength(1)
    form.name = '  Neu '
    form.lines[0]!.ref = 'article:3'
    form.lines[0]!.children.push(emptyLine(true), { ...emptyLine(true), ref: '' })
    form.lines.push(emptyLine())
    const input = formToPackage(form)
    expect(input).toMatchObject({ name: 'Neu', description: null })
    expect(input).not.toHaveProperty('id')
    expect(input.lines).toHaveLength(1)
    expect(input.lines[0]?.children).toEqual([{ itemType: 'custom', note: '', children: [] }])
  })
})
