// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect } from 'vitest'
import { applySections, exportTextFields, templateFromFile } from './documentExchange.ts'
import { TEMPLATE_PRESETS } from '../template/templatePresets.js'
import { createBlock } from '../template/blockModel.ts'

const presetBlocks = () => TEMPLATE_PRESETS[0].build(1).blocks
const byType = (blocks, type) => blocks.filter(b => b.type === type)

describe('exportTextFields', () => {
  it('names the text fields of every block type, no images, selects or columns', () => {
    const fields = exportTextFields()
    expect(fields.header).toEqual(['companyName', 'companySlogan'])
    expect(fields.footer).toContain('text')
    expect(fields['line-items']).toEqual([])
    expect(fields.header).not.toContain('logoUrl')
  })
})

describe('templateFromFile', () => {
  it('takes the blocks as exported and the edited text of every text field', () => {
    const exported = [
      createBlock('header', { companyName: '{{firma}}', logoUrl: '/uploads/a.png' }),
      createBlock('footer', { text: 'Danke' })
    ]
    const template = templateFromFile({
      documentTypeId: 2,
      marginTopMm: 10,
      marginRightMm: 11,
      marginBottomMm: 12,
      marginLeftMm: 13,
      cssContent: null,
      blocks: JSON.stringify(exported),
      fields: { '0.companyName': 'Muster GmbH {{firma}}', '1.text': 'Vielen Dank!\nBis bald.', '0.logoUrl': 'https://evil', '7.text': 'x' }
    }, 'Angebot aus Word')

    expect(template.name).toBe('Angebot aus Word')
    expect(template.documentTypeId).toBe(2)
    expect([template.marginTopMm, template.marginRightMm, template.marginBottomMm, template.marginLeftMm]).toEqual([10, 11, 12, 13])
    expect(template.cssContent).toBe('')
    expect(template.blocks[0].data.companyName).toBe('Muster GmbH {{firma}}')
    expect(template.blocks[0].data.logoUrl).toBe('/uploads/a.png')
    expect(template.blocks[1].data.text).toBe('Vielen Dank!\nBis bald.')
    expect(template.blocks).toHaveLength(2)
  })
})

describe('applySections', () => {
  it('maps labelled lines into the block the heading names, case and colon ignored', () => {
    const { blocks, fields, freeText } = applySections(presetBlocks(), [
      { heading: 'fußzeile:', paragraphs: ['text: Danke für Ihren Auftrag', 'Website: www.example.de'] }
    ])
    const footer = byType(blocks, 'footer')[0]
    expect(footer.data.text).toBe('Danke für Ihren Auftrag')
    expect(footer.data.website).toBe('www.example.de')
    expect(fields).toBe(2)
    expect(freeText).toBe(0)
  })

  it('puts an ordinary letter into the notes, before the document notes', () => {
    const { blocks, freeText } = applySections(presetBlocks(), [
      { heading: null, paragraphs: ['Sehr geehrte Damen und Herren,', 'anbei unsere Rechnung.'] },
      { heading: 'Zahlungsbedingungen', paragraphs: ['14 Tage netto.'] }
    ])
    const notes = byType(blocks, 'notes')
    expect(notes).toHaveLength(1)
    expect(notes[0].data.content).toBe(
      'Sehr geehrte Damen und Herren,\nanbei unsere Rechnung.\nZahlungsbedingungen\n14 Tage netto.\n\n{{notizen}}'
    )
    expect(freeText).toBe(4)
  })

  it('adds a block the file names but the preset lacks, before the footer', () => {
    const preset = presetBlocks().filter(b => b.type !== 'notes')
    const { blocks } = applySections(preset, [{ heading: 'Hinweise', paragraphs: ['Text: Neu'] }])
    const types = blocks.map(b => b.type)
    expect(types).toContain('notes')
    expect(types.indexOf('notes')).toBeLessThan(types.indexOf('footer'))
    expect(byType(blocks, 'notes')[0].data.content).toBe('Neu')
  })

  it('does not change the preset blocks it was given', () => {
    const preset = presetBlocks()
    const before = JSON.stringify(preset)
    applySections(preset, [{ heading: 'Fußzeile', paragraphs: ['Text: anders'] }])
    expect(JSON.stringify(preset)).toBe(before)
  })
})
