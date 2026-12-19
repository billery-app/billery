import { afterEach, describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import SettingsGroupHeader from './SettingsGroupHeader.vue'
import { session } from '../../services/platform/session.js'

async function mountHeader(areaId: string, extra: { fallbackTitle?: string; initialPath?: string; slots?: Record<string, string> } = {}) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/settings', component: { template: '<div />' } },
      { path: '/owners', component: { template: '<div />' } },
      { path: '/templates', component: { template: '<div />' } },
      { path: '/settings/:id', component: { template: '<div />' } }
    ]
  })
  await router.push(extra.initialPath ?? '/settings/mail')
  await router.isReady()
  const wrapper = mount(SettingsGroupHeader, {
    props: { areaId, ...(extra.fallbackTitle ? { fallbackTitle: extra.fallbackTitle } : {}) },
    slots: extra.slots,
    global: { plugins: [router] }
  })
  await flushPromises()
  return { wrapper, router }
}

afterEach(() => {
  session.mode = 'selfhost'
  session.user = null
  session.memberships = []
  session.activeTenantId = null
  session.desktop = false
  session.demo = false
})

describe('SettingsGroupHeader', () => {
  it('renders desktop tabs and mobile tab picker for multi-area groups and navigates on mobile selection', async () => {
    const { wrapper, router } = await mountHeader('mail', { initialPath: '/settings/mail' })

    expect(wrapper.get('h1').text()).toBe('E-Mail-Versand')
    expect(wrapper.get('[data-testid="settings-back"]').attributes('href')).toBe('/settings')
    expect(wrapper.findAll('[data-testid="settings-tabs"] a').map(a => a.text())).toEqual([
      'Absenderkonten',
      'E-Mail-Vorlagen'
    ])
    expect(wrapper.get('[data-testid="settings-tab-mail"]').attributes('aria-current')).toBe('page')

    const picker = wrapper.get('[data-testid="mobile-settings-tab"]')
    expect((picker.element as HTMLSelectElement).value).toBe('mail')
    expect(picker.findAll('option').map(o => o.text())).toEqual(['Absenderkonten', 'E-Mail-Vorlagen'])

    await picker.setValue('mailTemplates')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/settings/mail?tab=templates')
  })

  it('hides tabs and mobile picker for single-area groups and renders optional actions slot', async () => {
    const { wrapper } = await mountHeader('owners', {
      initialPath: '/owners',
      slots: { actions: '<button data-testid="header-action">Neu</button>' }
    })

    expect(wrapper.get('h1').text()).toBe('Firmendaten')
    expect(wrapper.find('[data-testid="settings-tabs"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="mobile-settings-tab"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="header-action"]').exists()).toBe(true)
  })

  it('falls back to fallbackTitle when no group matches the area id', async () => {
    const { wrapper } = await mountHeader('unknown', { fallbackTitle: 'Eigener Titel' })
    expect(wrapper.get('h1').text()).toBe('Eigener Titel')
    expect(wrapper.find('[data-testid="settings-tabs"]').exists()).toBe(false)
  })
})
