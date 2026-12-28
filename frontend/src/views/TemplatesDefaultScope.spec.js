import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'

const { TEMPLATES } = vi.hoisted(() => ({
  TEMPLATES: [
    { id: 4, name: 'Firma Standard', documentTypeId: 1, isDefault: true, documentSpecific: false, blocks: '[]' },
    { id: 5, name: 'Firma Klassisch', documentTypeId: 1, isDefault: false, documentSpecific: false, blocks: '[]' },
    { id: 6, name: '[doc #9] Firma Klassisch', documentTypeId: 1, isDefault: false, documentSpecific: true, blocks: '[]' }
  ]
}))

vi.mock('../services/api/templateService.js', () => ({
  default: { getTemplates: vi.fn(() => Promise.resolve({ data: TEMPLATES })) }
}))
vi.mock('../services/api/documentService.js', () => ({
  default: { exportTemplate: vi.fn(() => Promise.resolve({ data: new Blob(['x']) })) }
}))
vi.mock('../utils/fileValidation.ts', () => ({ downloadBlob: vi.fn() }))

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
    global: { plugins: [router], stubs: { TemplateThumbnail: true, TemplateEditor: true, TemplateStartModal: true } }
  })
  await flushPromises()
  return wrapper
}

/** Whether the card titled `name` offers the "Als Standard" button. */
function offersMakeDefault(wrapper, name) {
  const card = wrapper.findAll('.template-card').find(c => c.find('h3').text() === name)
  expect(card, `card ${name}`).toBeDefined()
  return card.findAll('button').some(b => b.text() === 'Als Standard')
}

describe('TemplatesView: only company templates can become the default (#186)', () => {
  it('offers "Als Standard" for a company template that is not the default', async () => {
    const wrapper = await mountTemplates()
    expect(offersMakeDefault(wrapper, 'Firma Klassisch')).toBe(true)
    expect(offersMakeDefault(wrapper, 'Firma Standard')).toBe(false)
  })

  it('does not offer "Als Standard" for a document-specific template', async () => {
    const wrapper = await mountTemplates()
    expect(offersMakeDefault(wrapper, '[doc #9] Firma Klassisch')).toBe(false)
  })
})
