import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { session } from '../services/platform/session.js'

const { TEMPLATES } = vi.hoisted(() => ({
  TEMPLATES: [
    { id: 4, name: 'Rechnung/Modern', documentTypeId: 1, isDefault: true, blocks: '[]' },
    { id: 5, name: 'Rechnung/Klassisch', documentTypeId: 1, isDefault: false, blocks: '[]' }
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

/** ACTIVE first (the positive control), then every role in a closed or suspended company. */
const CASES = [
  ['ACTIVE', 'OWNER', true],
  ...['CLOSED', 'SUSPENDED'].flatMap(status => ['OWNER', 'ACCOUNTANT', 'READER'].map(role => [status, role, false]))
]

function enter(status, role) {
  session.mode = 'saas'
  session.status = 'ready'
  session.activeTenantId = 1
  session.memberships = [{ tenantId: 1, tenantName: 'Firma', role, status }]
}

/** Usable: present, visible, not disabled itself and not inside a disabled fieldset. */
function usableElement(found) {
  if (!found || !found.exists() || !found.isVisible()) return false
  return !found.element.matches(':disabled') && !found.element.closest('fieldset[disabled]')
}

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
    attachTo: document.body,
    global: { plugins: [router], stubs: { TemplateThumbnail: true, TemplateEditor: true, TemplateStartModal: true } }
  })
  await flushPromises()
  return wrapper
}

async function check(writable, label) {
  const wrapper = await mountTemplates()
  expect(usableElement(wrapper.find('[data-tour="template-new"]')), `${label}: new template`).toBe(writable)
  const cards = wrapper.findAll('.template-card')
  expect(cards.length, `${label}: templates listed`).toBe(2)
  for (const card of cards) {
    const name = card.find('h3').text()
    const button = text => card.findAll('button').find(b => b.text().trim() === text)
    expect(usableElement(card.find('[data-tour="template-edit"]')), `${label} ${name}: edit`).toBe(writable)
    const thumb = card.find('.thumb-button')
    expect(usableElement(thumb), `${label} ${name}: thumbnail opens the editor`).toBe(writable)
    if (writable) {
      expect(thumb.attributes('title'), `${label} ${name}: thumbnail title`).toBe(`${name} bearbeiten`)
    } else if (thumb.exists()) {
      // a button that cannot be used promises neither editing nor viewing
      expect(thumb.attributes('title') ?? '', `${label} ${name}: thumbnail title`).not.toMatch(/bearbeiten|anzeigen/i)
    }
    expect(usableElement(button('DOCX')), `${label} ${name}: DOCX`).toBe(true)
    expect(usableElement(button('ODT')), `${label} ${name}: ODT`).toBe(true)
    if (name === 'Rechnung/Klassisch') {
      expect(usableElement(button('Als Standard')), `${label} ${name}: make default`).toBe(writable)
      expect(usableElement(card.find('.btn-danger')), `${label} ${name}: delete`).toBe(writable)
    }
  }
  wrapper.unmount()
}

describe('templates in a closed or suspended company (#174)', () => {
  afterEach(() => {
    session.mode = 'selfhost'
    session.status = 'loading'
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it('lists the templates and their downloads without any write action', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      await check(writable, `${status} ${role}`)
    }
  })
})
