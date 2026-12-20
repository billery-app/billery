import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import UpdateSettings from './UpdateSettings.vue'
import { session } from '../../services/platform/session.js'

const NEWER = {
  current: '0.3.0',
  configurable: true,
  enabled: true,
  failed: false,
  latest: '0.4.0',
  available: true,
  releaseUrl: 'https://github.com/billery-app/billery/releases/tag/v0.4.0',
  checkedAt: '2026-12-01T10:00:00Z'
}

function api(state, more = {}) {
  return { get: vi.fn().mockResolvedValue(state), setEnabled: vi.fn(), ...more }
}

async function render(props) {
  const wrapper = mount(UpdateSettings, { props })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  delete window.__TAURI__
  session.desktop = false
  session.availableUpdate = ''
})

describe('UpdateSettings (#54)', () => {
  it('shows a newer release with its notes and, self-hosted, the update procedure', async () => {
    const wrapper = await render({ api: api(NEWER) })
    expect(session.availableUpdate).toBe('0.4.0')
    expect(wrapper.get('[data-testid="update-current"]').text()).toBe('0.3.0')
    const notice = wrapper.get('[data-testid="update-available"]')
    expect(notice.text()).toContain('Version 0.4.0 ist verfügbar.')
    expect(notice.get('a').attributes('href')).toBe(NEWER.releaseUrl)
    expect(notice.text()).toContain('docker compose pull')
    expect(wrapper.find('[data-testid="update-install"]').exists()).toBe(false)
  })

  it('says when Billery is up to date, and checks again on request', async () => {
    session.availableUpdate = '0.4.0'
    const service = api({ ...NEWER, latest: '0.3.0', available: false })
    const wrapper = await render({ api: service })
    expect(session.availableUpdate).toBe('')
    expect(wrapper.find('[data-testid="update-current-ok"]').exists()).toBe(true)
    service.get.mockResolvedValue(NEWER)
    await wrapper.get('[data-testid="update-refresh"]').trigger('click')
    await flushPromises()
    expect(service.get).toHaveBeenLastCalledWith(true)
    expect(session.availableUpdate).toBe('0.4.0')
    expect(wrapper.find('[data-testid="update-available"]').exists()).toBe(true)
  })

  it('switches the check off and on, and explains what it sends', async () => {
    const service = api(NEWER, { setEnabled: vi.fn().mockResolvedValue({ current: '0.3.0', configurable: true, enabled: false }) })
    const wrapper = await render({ api: service })
    expect(session.availableUpdate).toBe('0.4.0')
    expect(wrapper.text()).toContain('GitHub sieht dabei die Internetadresse')
    await wrapper.get('[data-testid="update-enabled"]').setValue(false)
    await flushPromises()
    expect(service.setEnabled).toHaveBeenCalledWith(false)
    expect(session.availableUpdate).toBe('')
    expect(wrapper.find('[data-testid="update-available"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="update-enabled"]').element.checked).toBe(false)
  })

  it('names why the check cannot run: a dev build or the operator', async () => {
    let wrapper = await render({ api: api({ current: 'dev', configurable: false, enabled: false }) })
    expect(wrapper.get('[data-testid="update-off"]').text()).toContain('Entwicklungsversion')
    expect(wrapper.find('[data-testid="update-enabled"]').exists()).toBe(false)
    wrapper = await render({ api: api({ current: '0.3.0', configurable: false, enabled: false }) })
    expect(wrapper.get('[data-testid="update-off"]').text()).toContain('BILLERY_UPDATE_CHECK=false')
  })

  it('says when GitHub could not be asked', async () => {
    const wrapper = await render({ api: api({ current: '0.3.0', configurable: true, enabled: true, failed: true }) })
    expect(wrapper.find('[data-testid="update-failed"]').exists()).toBe(true)
  })

  describe('in the desktop app', () => {
    function desktop() {
      session.desktop = true
      window.__TAURI__ = { updater: { check: vi.fn() } }
    }

    it('backs up first, then installs and reports the download', async () => {
      desktop()
      const order = []
      const backups = { backupNow: vi.fn(async () => { order.push('backup') }) }
      const installer = vi.fn(async onProgress => {
        order.push('install')
        onProgress(0.5)
        return 'installed'
      })
      const wrapper = await render({ api: api(NEWER), backups, installer })
      await wrapper.get('[data-testid="update-install"]').trigger('click')
      await flushPromises()
      expect(order).toEqual(['backup', 'install'])
      expect(wrapper.get('[data-testid="update-step"]').text()).toContain('Update installiert')
    })

    it('installs nothing when the backup fails', async () => {
      desktop()
      const backups = { backupNow: vi.fn().mockRejectedValue(new Error('voll')) }
      const installer = vi.fn()
      const wrapper = await render({ api: api(NEWER), backups, installer })
      await wrapper.get('[data-testid="update-install"]').trigger('click')
      await flushPromises()
      expect(installer).not.toHaveBeenCalled()
      expect(wrapper.get('[data-testid="update-error"]').text()).toContain('Datensicherung ist fehlgeschlagen')
    })

    it('points to the release page when there is no update for this kind of installation', async () => {
      desktop()
      const backups = { backupNow: vi.fn().mockResolvedValue({}) }
      const installer = vi.fn().mockRejectedValue(
        'None of the fallback platforms `["windows-x86_64-msi","windows-x86_64"]` were found in the response `platforms` object'
      )
      const wrapper = await render({ api: api(NEWER), backups, installer })
      await wrapper.get('[data-testid="update-install"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-testid="update-error"]').text()).toContain('kein automatisches Update')
    })

    it('reports any other failure with its reason', async () => {
      desktop()
      const backups = { backupNow: vi.fn().mockResolvedValue({}) }
      const installer = vi.fn().mockRejectedValue(new Error('signature verification failed'))
      const wrapper = await render({ api: api(NEWER), backups, installer })
      await wrapper.get('[data-testid="update-install"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-testid="update-error"]').text()).toContain('signature verification failed')
    })
  })
})
