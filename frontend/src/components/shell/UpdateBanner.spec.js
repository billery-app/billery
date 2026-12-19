import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import UpdateBanner, { DISMISSED } from './UpdateBanner.vue'
import { session } from '../../services/platform/session.js'

function memoryStore(initial = {}) {
  const values = { ...initial }
  return { getItem: key => (key in values ? values[key] : null), setItem: (key, value) => { values[key] = value }, values }
}

function api(state) {
  return { get: vi.fn().mockResolvedValue(state) }
}

async function render(props) {
  const wrapper = mount(UpdateBanner, { props, global: { stubs: { RouterLink: RouterLinkStub } } })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  session.mode = 'selfhost'
  session.demo = false
  session.status = 'ready'
  session.availableUpdate = ''
})

afterEach(() => {
  session.mode = 'selfhost'
  session.demo = false
  session.availableUpdate = ''
})

describe('UpdateBanner (#54)', () => {
  it('announces a newer release and leads to Einstellungen → Updates', async () => {
    const wrapper = await render({ api: api({ available: true, latest: '0.4.0' }), storage: memoryStore() })
    expect(wrapper.get('[data-testid="update-banner"]').text()).toContain('Billery 0.4.0 ist verfügbar.')
    expect(wrapper.getComponent(RouterLinkStub).props('to')).toBe('/settings/updates')
    expect(session.availableUpdate).toBe('0.4.0')
  })

  it('stays away for a dismissed version, and comes back for the next one', async () => {
    const storage = memoryStore()
    let wrapper = await render({ api: api({ available: true, latest: '0.4.0' }), storage })
    await wrapper.get('[data-testid="update-banner-dismiss"]').trigger('click')
    expect(storage.values[DISMISSED]).toBe('0.4.0')
    expect(wrapper.find('[data-testid="update-banner"]').exists()).toBe(false)
    wrapper = await render({ api: api({ available: true, latest: '0.4.0' }), storage })
    expect(wrapper.find('[data-testid="update-banner"]').exists()).toBe(false)
    expect(session.availableUpdate).toBe('0.4.0')
    wrapper = await render({ api: api({ available: true, latest: '0.5.0' }), storage })
    expect(wrapper.find('[data-testid="update-banner"]').exists()).toBe(true)
  })

  it('says nothing without an update, when the server fails, in SaaS or in the demo', async () => {
    expect((await render({ api: api({ available: false, latest: '0.3.0' }), storage: memoryStore() })).html()).not.toContain('update-banner')
    const failing = { get: vi.fn().mockRejectedValue(new Error('500')) }
    expect((await render({ api: failing, storage: memoryStore() })).html()).not.toContain('update-banner')
    session.mode = 'saas'
    const saas = api({ available: true, latest: '0.4.0' })
    await render({ api: saas, storage: memoryStore() })
    expect(saas.get).not.toHaveBeenCalled()
    session.mode = 'selfhost'
    session.demo = true
    const demo = api({ available: true, latest: '0.4.0' })
    await render({ api: demo, storage: memoryStore() })
    expect(demo.get).not.toHaveBeenCalled()
  })
})
