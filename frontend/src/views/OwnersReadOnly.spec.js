import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { session } from '../services/platform/session.js'
import OwnersView from './OwnersView.vue'
import OwnerLogoField from '../components/masterdata/OwnerLogoField.vue'

const owners = vi.hoisted(() => ({ list: [] }))
vi.mock('../services/api/ownerService.js', () => ({
  default: {
    getOwners: vi.fn(() => Promise.resolve({ data: owners.list })),
    createOwner: vi.fn(),
    updateOwner: vi.fn(),
    deleteOwner: vi.fn()
  }
}))

const OWNER = {
  id: 1, firstName: 'Max', lastName: 'Muster', companyName: 'Muster GmbH', companyType: '', street: 'Weg', houseNumber: 1,
  postalCode: '12345', city: 'Stadt', phone: '', email: 'max@example.de', url: '', taxId: '', iban: '', logoUrl: '/uploads/logo.png'
}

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
const visible = (wrapper, selector) => wrapper.find(selector).exists() && wrapper.find(selector).isVisible()

async function mountOwners() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/owners', component: OwnersView },
      { path: '/settings', component: { template: '<div />' } },
      { path: '/settings/:id', component: { template: '<div />' } }
    ]
  })
  await router.push('/owners')
  await router.isReady()
  const wrapper = mount(OwnersView, { attachTo: document.body, global: { plugins: [router] } })
  await flushPromises()
  return wrapper
}

/** The logo field: the logo stays visible, upload, remove and the hint only in an active company. */
function checkLogo(wrapper, writable, label) {
  expect(wrapper.find('[data-testid="owner-logo"]').exists(), `${label}: logo field`).toBe(true)
  expect(wrapper.find('[data-testid="owner-logo"] img').exists(), `${label}: logo shown`).toBe(true)
  expect(wrapper.find('[data-testid="owner-logo"] img').attributes('src'), label).toBe('/uploads/logo.png')
  expect(visible(wrapper, '[data-testid="owner-logo"] label'), `${label}: upload label`).toBe(writable)
  expect(visible(wrapper, '[data-testid="owner-logo"] .owner-logo-hint'), `${label}: logo hint`).toBe(writable)
  if (writable) {
    expect(usable(wrapper, '[data-testid="owner-logo-file"]'), `${label}: upload`).toBe(true)
    expect(usable(wrapper, '[data-testid="owner-logo-remove"]'), `${label}: remove`).toBe(true)
  } else {
    expect(visible(wrapper, '[data-testid="owner-logo-remove"]'), `${label}: remove`).toBe(false)
    expect(usable(wrapper, '[data-testid="owner-logo-file"]'), `${label}: upload`).toBe(false)
  }
}

async function check(writable, label) {
  owners.list = []
  const empty = await mountOwners()
  expect(usable(empty, '[data-tour="owner-new"]'), `${label}: new owner`).toBe(writable)
  empty.unmount()

  owners.list = [OWNER]
  const wrapper = await mountOwners()
  const row = wrapper.find('tr.clickable-row')
  expect(row.exists(), `${label}: owner listed`).toBe(true)
  await row.trigger('click')
  await flushPromises()
  expect(wrapper.find('.modal-panel').exists(), `${label}: form opens`).toBe(true)
  expect(wrapper.find('.modal-panel').isVisible(), label).toBe(true)
  expect(wrapper.find('#owner-lastName').exists(), label).toBe(true)
  expect(wrapper.find('#owner-lastName').element.value, label).toBe('Muster')
  for (const field of ['#owner-firstName', '#owner-lastName', '#owner-companyName', '#owner-street', '#owner-iban']) {
    expect(usable(wrapper, field), `${label}: ${field}`).toBe(writable)
  }
  expect(usable(wrapper, '[data-tour="owner-form-save"]'), `${label}: save`).toBe(writable)
  expect(usable(wrapper, '.modal-panel .form-actions .btn-danger'), `${label}: delete`).toBe(writable)
  expect(usable(wrapper, '[data-testid="owner-cancel"]'), `${label}: close the form`).toBe(true)
  checkLogo(wrapper, writable, `${label} (owner form)`)
  wrapper.unmount()

  const field = mount(OwnerLogoField, { attachTo: document.body, props: { modelValue: '/uploads/logo.png' } })
  checkLogo(field, writable, `${label} (logo field)`)
  field.unmount()
}

describe('company data in a closed or suspended company (#174)', () => {
  afterEach(() => {
    owners.list = []
    session.mode = 'selfhost'
    session.status = 'loading'
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it('shows the owner and the logo without any write action', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      await check(writable, `${status} ${role}`)
    }
  })
})
