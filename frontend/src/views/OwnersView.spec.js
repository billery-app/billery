import { afterEach, describe, it, expect, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { session } from '../services/platform/session.js'

const owners = vi.hoisted(() => ({ list: [], error: null }))
vi.mock('../services/api/ownerService.js', () => ({
  default: {
    getOwners: vi.fn(() => (owners.error ? Promise.reject(owners.error) : Promise.resolve({ data: owners.list })))
  }
}))

import OwnersView from './OwnersView.vue'

const OwnerModalStub = {
  name: 'OwnerModal',
  props: ['visible', 'owner', 'showDeleteAction'],
  template: `
    <div v-if="visible" data-testid="owner-modal" :data-mode="owner ? 'edit' : 'create'">
      <input id="owner-taxId" />
      <input id="owner-iban" />
    </div>
  `
}

const newButton = wrapper => wrapper.findAll('button').filter(b => b.text() === 'Firmendaten anlegen')
const mounted = []

async function mountOwners(path = '/owners') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/owners', component: OwnersView },
      { path: '/settings', component: { template: '<div />' } },
      { path: '/settings/:id', component: { template: '<div />' } }
    ]
  })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(OwnersView, {
    attachTo: document.body,
    global: { plugins: [router], stubs: { OwnerModal: OwnerModalStub } }
  })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

afterEach(() => {
  while (mounted.length) mounted.pop().unmount()
  owners.list = []
  owners.error = null
  session.mode = 'selfhost'
  session.user = null
  session.memberships = []
  session.activeTenantId = null
})

describe('OwnersView', () => {
  it('offers "Firmendaten anlegen" only while there is no owner (one per company)', async () => {
    owners.list = []
    const empty = await mountOwners()
    expect(newButton(empty)).toHaveLength(1)

    owners.list = [{ id: 1, firstName: 'Max', lastName: 'Muster', companyName: 'Muster GmbH' }]
    const withOwner = await mountOwners()
    expect(newButton(withOwner)).toHaveLength(0)
  })

  it('renders the shared settings header without tabs in self-host and role-filtered tabs in SaaS', async () => {
    const selfhost = await mountOwners()
    expect(selfhost.get('h1').text()).toBe('Firmendaten')
    expect(selfhost.get('[data-testid="settings-back"]').attributes('href')).toBe('/settings')
    expect(selfhost.find('[data-testid="settings-tabs"]').exists()).toBe(false)

    session.mode = 'saas'
    session.user = { id: 'u', email: 'anna@example.com' }
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' }]
    session.activeTenantId = 1
    const saasOwner = await mountOwners()
    expect(saasOwner.get('h1').text()).toBe('Unternehmen & Konto')
    expect(saasOwner.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Firmendaten',
      'Konto',
      'Team & Zugriff'
    ])
    expect(saasOwner.get('[data-testid="settings-tab-owners"]').attributes('aria-current')).toBe('page')

    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'READER' }]
    const saasReader = await mountOwners()
    expect(saasReader.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Firmendaten',
      'Konto'
    ])
  })

  it('opens the modal and focuses #owner-taxId or #owner-iban in self-host with or without an existing owner', async () => {
    owners.list = [{ id: 1, firstName: 'Max', lastName: 'Muster', companyName: 'Muster GmbH' }]
    const editTax = await mountOwners('/owners#owner-taxId')
    expect(editTax.get('[data-testid="owner-modal"]').attributes('data-mode')).toBe('edit')
    expect(document.activeElement?.id).toBe('owner-taxId')

    owners.list = []
    const createIban = await mountOwners('/owners#owner-iban')
    expect(createIban.get('[data-testid="owner-modal"]').attributes('data-mode')).toBe('create')
    expect(document.activeElement?.id).toBe('owner-iban')
  })

  it('ignores #owner-taxId and #owner-iban in SaaS mode, on load error, or for unrelated hashes', async () => {
    owners.list = [{ id: 1, firstName: 'Max', lastName: 'Muster', companyName: 'Muster GmbH' }]
    session.mode = 'saas'
    session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'OWNER' }]
    session.activeTenantId = 1
    const saasView = await mountOwners('/owners#owner-taxId')
    expect(saasView.find('[data-testid="owner-modal"]').exists()).toBe(false)

    session.mode = 'selfhost'
    owners.error = new Error('boom')
    const errorView = await mountOwners('/owners#owner-iban')
    expect(errorView.find('[data-testid="owner-modal"]').exists()).toBe(false)

    owners.error = null
    const otherHash = await mountOwners('/owners#other')
    expect(otherHash.find('[data-testid="owner-modal"]').exists()).toBe(false)
  })
})
