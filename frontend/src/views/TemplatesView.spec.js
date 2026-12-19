import { afterEach, describe, it, expect, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { session } from '../services/platform/session.js'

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

async function mountTemplates() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/templates', component: TemplatesView },
      { path: '/settings', component: { template: '<div />' } },
      { path: '/settings/:id', component: { template: '<div />' } }
    ]
  })
  await router.push('/templates')
  await router.isReady()
  const wrapper = mount(TemplatesView, {
    global: {
      plugins: [router],
      stubs: { TemplateThumbnail: true, TemplateEditor: true, TemplateStartModal: true }
    }
  })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  session.mode = 'selfhost'
  session.user = null
  session.memberships = []
  session.activeTenantId = null
})

describe('TemplatesView', () => {
  it('exports a template as DOCX with the text fields of every block type and a safe file name', async () => {
    const wrapper = await mountTemplates()

    await wrapper.findAll('button').find(b => b.text() === 'DOCX').trigger('click')
    await flushPromises()

    expect(documentAPI.exportTemplate).toHaveBeenCalledWith(4, 'docx', expect.objectContaining({
      footer: expect.arrayContaining(['text', 'website']),
      'line-items': []
    }))
    expect(downloadBlob).toHaveBeenCalledWith(expect.any(Blob), 'Rechnung Modern.docx')
  })

  it('renders the shared settings group header with role-filtered document tabs', async () => {
    const selfhost = await mountTemplates()
    expect(selfhost.get('h1').text()).toBe('Dokumentvorlagen')
    expect(selfhost.get('[data-testid="settings-back"]').attributes('href')).toBe('/settings')
    expect(selfhost.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Vorlagen & Layouts',
      'Textbausteine',
      'Nummernkreise',
      'Mahnungen'
    ])
    expect(selfhost.get('[data-testid="settings-tab-templates"]').attributes('aria-current')).toBe('page')

    session.mode = 'saas'
    session.user = { id: 'u', email: 'anna@example.com' }
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'ACCOUNTANT' }]
    session.activeTenantId = 1
    const accountant = await mountTemplates()
    expect(accountant.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Vorlagen & Layouts',
      'Textbausteine'
    ])
  })
})
