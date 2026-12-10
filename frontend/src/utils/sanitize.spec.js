import { describe, it, expect } from 'vitest'
import { escapeHtml, escapeBlockData } from './sanitize.ts'
import { BLOCK_TYPES } from './template/blockRegistry.ts'

describe('escapeHtml / escapeBlockData', () => {
  it('escapes the HTML special characters of plain text', () => {
    expect(escapeHtml('Müller & Söhne <GmbH> "x"')).toBe(
      'Müller &amp; Söhne &lt;GmbH&gt; &quot;x&quot;'
    )
  })

  it('escapes strings recursively and leaves numbers and booleans alone', () => {
    const data = {
      companyName: '<img src=x onerror=alert(1)>',
      items: [{ description: 'A & B', quantity: 2, rate: 1.5 }],
      show: true
    }
    expect(escapeBlockData(data)).toEqual({
      companyName: '&lt;img src=x onerror=alert(1)&gt;',
      items: [{ description: 'A &amp; B', quantity: 2, rate: 1.5 }],
      show: true
    })
  })

  it('makes a real block render user text inert', () => {
    const header = BLOCK_TYPES.find(b => b.type === 'header')
    const html = header.render(
      escapeBlockData({ ...header.defaultData, companyName: '<img src=x onerror=alert(1)>' }),
      header.defaultConfig
    )
    expect(html).not.toContain('<img src=x')
    expect(html).toContain('&lt;img src=x onerror=alert(1)&gt;')
  })
})
