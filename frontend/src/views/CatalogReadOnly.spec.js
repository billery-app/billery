import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../services/platform/session.js'
import ArticlesServicesView from './ArticlesServicesView.vue'

const { ARTICLE, SERVICE, EQUIPMENT, PACKAGE } = vi.hoisted(() => {
  const ARTICLE = { id: 3, name: 'Silikon', description: '', unit: 'Kartusche', purchasePrice: 4, salesPrice: 8.9, taxRate: 19 }
  const SERVICE = { id: 7, name: 'Arbeitsstunde', description: '', hourlyRate: 65, unit: 'Std', taxRate: 19 }
  const EQUIPMENT = { id: 11, name: 'Bohrmaschine', purchaseValue: 300, acquisitionDate: '2026-01-01', expectedLifetimeMonths: 36, monthlyOperatingCost: 5, residualValue: 0, status: 'active', notes: '' }
  const PACKAGE = {
    id: 21, name: 'Bad-Paket', description: 'Fugen',
    lines: [{ itemType: 'SERVICE', itemId: 7, quantity: 2, itemName: 'Arbeitsstunde', catalogPrice: 65, taxRate: 19, children: [] }]
  }
  return { ARTICLE, SERVICE, EQUIPMENT, PACKAGE }
})

vi.mock('../services/api/articleService.js', () => ({
  default: {
    getArticles: vi.fn(() => Promise.resolve({ data: [ARTICLE] })),
    getServices: vi.fn(() => Promise.resolve({ data: [SERVICE] }))
  }
}))
vi.mock('../services/api/equipmentService.js', () => ({
  default: {
    getAll: vi.fn(() => Promise.resolve({ data: [EQUIPMENT] })),
    getSummary: vi.fn(() => Promise.resolve({ data: [] })),
    getUsage: vi.fn(() => Promise.resolve({ data: [] }))
  }
}))
vi.mock('../services/api/packageService.ts', () => ({
  default: {
    list: vi.fn(() => Promise.resolve({ items: [PACKAGE], hasNext: false })),
    get: vi.fn(() => Promise.resolve(PACKAGE)),
    save: vi.fn(),
    remove: vi.fn()
  }
}))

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
const usable = (wrapper, selector) => usableElement(wrapper.find(selector))

async function mountCatalog() {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/articles-services', component: ArticlesServicesView }] })
  await router.push('/articles-services')
  await router.isReady()
  const wrapper = mount(ArticlesServicesView, { attachTo: document.body, global: { plugins: [router] } })
  await flushPromises()
  return wrapper
}

async function tab(wrapper, selector) {
  expect(wrapper.find(selector).exists()).toBe(true)
  await wrapper.find(selector).trigger('click')
  await flushPromises()
}

/** Clicks the table row that names the entry; reading it must stay possible. */
async function openRow(wrapper, name, label) {
  const row = wrapper.findAll('tr.clickable-row').find(r => r.text().includes(name))
  expect(row, `${label}: row ${name}`).toBeTruthy()
  await row.trigger('click')
  await flushPromises()
}

/** The open form shows the entry; its fields, save and delete follow the company status. */
function checkForm(wrapper, nameField, name, writable, label) {
  expect(wrapper.find('.modal-panel').exists(), `${label}: form opens`).toBe(true)
  expect(wrapper.find('.modal-panel').isVisible(), label).toBe(true)
  expect(wrapper.find(nameField).exists(), `${label}: name field`).toBe(true)
  expect(wrapper.find(nameField).element.value, label).toBe(name)
  expect(usable(wrapper, nameField), `${label}: name field`).toBe(writable)
  expect(usable(wrapper, '.modal-panel .form-actions .btn-primary'), `${label}: save`).toBe(writable)
  expect(usable(wrapper, '.modal-panel .form-actions .btn-danger'), `${label}: delete`).toBe(writable)
}

async function check(writable, label) {
  const wrapper = await mountCatalog()

  // articles: new, price adjustment and the item form
  expect(usable(wrapper, '[data-tour="catalog-new"]'), `${label}: new article`).toBe(writable)
  expect(usable(wrapper, '[data-testid="price-adjust-open"]'), `${label}: price adjustment`).toBe(writable)
  await openRow(wrapper, 'Silikon', label)
  checkForm(wrapper, '.modal-panel form input', 'Silikon', writable, `${label} article`)
  expect(usable(wrapper, '[data-testid="article-note"]'), `${label}: article note`).toBe(writable)
  await wrapper.findAll('.modal-panel .form-actions .btn-secondary').at(-1).trigger('click')
  await flushPromises()

  // services
  await tab(wrapper, '[data-tour="catalog-tab-services"]')
  expect(usable(wrapper, '[data-tour="catalog-new"]'), `${label}: new service`).toBe(writable)
  expect(usable(wrapper, '[data-testid="price-adjust-open"]'), `${label}: price adjustment`).toBe(writable)

  // equipment: the form with the device name
  await tab(wrapper, '[data-tour="catalog-equipment"]')
  expect(usable(wrapper, '[data-tour="catalog-new"]'), `${label}: new equipment`).toBe(writable)
  await openRow(wrapper, 'Bohrmaschine', label)
  checkForm(wrapper, '.modal-panel form input', 'Bohrmaschine', writable, `${label} equipment`)
  expect(usable(wrapper, '.modal-panel select'), `${label}: equipment status`).toBe(writable)
  await wrapper.findAll('.modal-panel .form-actions .btn-secondary').at(-1).trigger('click')
  await flushPromises()

  // packages: the panel and the package dialog with its lines
  await tab(wrapper, '[data-testid="catalog-tab-packages"]')
  expect(usable(wrapper, '[data-tour="catalog-new"]'), `${label}: new package`).toBe(writable)
  expect(wrapper.find('[data-testid="package-row"]').exists(), `${label}: package listed`).toBe(true)
  await wrapper.find('[data-testid="package-row"]').trigger('click')
  await flushPromises()
  expect(wrapper.find('[data-testid="package-modal"]').exists(), `${label}: package dialog`).toBe(true)
  checkForm(wrapper, '[data-testid="package-name"]', 'Bad-Paket', writable, `${label} package`)
  expect(usable(wrapper, '[data-testid="package-save"]'), `${label}: package save`).toBe(writable)
  expect(wrapper.find('[data-testid="package-line"]').exists(), `${label}: package line`).toBe(true)
  expect(usable(wrapper, '[data-testid="package-line-entry"]'), `${label}: line entry`).toBe(writable)
  expect(usable(wrapper, '[data-testid="package-line-quantity"]'), `${label}: line quantity`).toBe(writable)
  expect(usable(wrapper, '[data-testid="package-line"] .btn-danger'), `${label}: remove line`).toBe(writable)
  expect(usable(wrapper, '[data-testid="package-add-sub"]'), `${label}: add sub-line`).toBe(writable)
  expect(usable(wrapper, '[data-testid="package-add-line"]'), `${label}: add line`).toBe(writable)
  wrapper.unmount()
}

describe('catalog in a closed or suspended company (#174)', () => {
  beforeEach(() => vi.clearAllMocks())
  afterEach(() => {
    session.mode = 'selfhost'
    session.status = 'loading'
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it('shows articles, services, equipment and packages without any write action', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      await check(writable, `${status} ${role}`)
    }
  })
})
