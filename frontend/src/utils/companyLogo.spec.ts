import { describe, expect, it, vi } from 'vitest'
import { applyLogoToDefaultTemplates } from './companyLogo.ts'

const header = { id: 'h1', type: 'header', order: 0, data: { logoUrl: '/uploads/old.png', companyName: '{{firma}}' }, config: {} }
const meta = { id: 'm1', type: 'invoice-meta', order: 0, data: {}, config: {} }

function api(templates: Array<Record<string, unknown>>) {
  const stored = new Map(templates.map(t => [t.id as number, t]))
  return {
    getTemplates: vi.fn().mockResolvedValue({ data: templates }),
    getTemplate: vi.fn(async (id: number) => ({ data: stored.get(id) })),
    updateTemplate: vi.fn().mockResolvedValue({})
  }
}

describe('applyLogoToDefaultTemplates (#94)', () => {
  it('sets the logo in the header of every default template and keeps everything else', async () => {
    const templates = [
      { id: 1, name: 'Rechnung', isDefault: true, documentSpecific: false, cssContent: 'x', blocks: JSON.stringify([header]) },
      { id: 2, name: 'Angebot', isDefault: true, documentSpecific: false, blocks: JSON.stringify([meta]) },
      { id: 3, name: 'Alt', isDefault: false, documentSpecific: false, blocks: JSON.stringify([header]) },
      { id: 4, name: 'Nur für RE-1', isDefault: true, documentSpecific: true, blocks: JSON.stringify([header]) }
    ]
    const service = api(templates)
    expect(await applyLogoToDefaultTemplates('/uploads/new.png', service)).toBe(2)

    expect(service.updateTemplate.mock.calls.map(call => call[0])).toEqual([1, 2])
    const [, first] = service.updateTemplate.mock.calls[0]
    expect(first).toMatchObject({ id: 1, name: 'Rechnung', cssContent: 'x', isDefault: true })
    const firstHeader = JSON.parse(first.blocks).find((block: { type: string }) => block.type === 'header')
    expect(firstHeader.data.logoUrl).toBe('/uploads/new.png')
    expect(firstHeader.data.companyName).toBe('{{firma}}')

    // a template without a header gets one at the top, as in the editor
    const second = JSON.parse(service.updateTemplate.mock.calls[1][1].blocks)
    expect(second[0].type).toBe('header')
    expect(second[0].data.logoUrl).toBe('/uploads/new.png')
  })

  it('removes the logo with an empty address', async () => {
    const service = api([{ id: 1, isDefault: true, blocks: JSON.stringify([header]) }])
    await applyLogoToDefaultTemplates('', service)
    const blocks = JSON.parse(service.updateTemplate.mock.calls[0][1].blocks)
    expect(blocks[0].data.logoUrl).toBe('')
  })
})
