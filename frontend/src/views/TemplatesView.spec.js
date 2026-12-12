import { describe, it, expect, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

const template = {
  id: 4,
  name: 'Rechnung/Modern',
  documentTypeId: 1,
  isDefault: true,
  blocks: JSON.stringify([
    { id: 'f', type: 'footer', order: 0, data: { text: 'Danke!', website: '{{website}}' }, config: {} }
  ])
}

vi.mock('../services/api/templateService.js', () => ({
  default: { getTemplates: vi.fn(() => Promise.resolve({ data: [template] })) }
}))
vi.mock('../services/api/documentService.js', () => ({
  default: { exportTemplate: vi.fn(() => Promise.resolve({ data: new Blob(['x']) })) }
}))
vi.mock('../utils/fileValidation.ts', () => ({ downloadBlob: vi.fn() }))

import documentAPI from '../services/api/documentService.js'
import { downloadBlob } from '../utils/fileValidation.ts'
import TemplatesView from './TemplatesView.vue'

describe('TemplatesView export', () => {
  it('exports a template as DOCX with the text fields of every block type and a safe file name', async () => {
    const wrapper = mount(TemplatesView, {
      global: { stubs: { TemplateThumbnail: true, TemplateEditor: true, TemplateStartModal: true } }
    })
    await flushPromises()

    await wrapper.findAll('button').find(b => b.text() === 'DOCX').trigger('click')
    await flushPromises()

    expect(documentAPI.exportTemplate).toHaveBeenCalledWith(4, 'docx', expect.objectContaining({
      footer: expect.arrayContaining(['text', 'website']),
      'line-items': []
    }))
    expect(downloadBlob).toHaveBeenCalledWith(expect.any(Blob), 'Rechnung Modern.docx')
  })
})
