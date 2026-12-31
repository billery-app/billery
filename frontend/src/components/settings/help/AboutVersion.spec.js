import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import AboutVersion from './AboutVersion.vue'
import ThirdPartyLicenses from './ThirdPartyLicenses.vue'
import HelpFaq from './HelpFaq.vue'
import { session } from '../../../services/platform/session.js'

afterEach(() => {
  session.mode = 'selfhost'
  session.demo = false
  session.version = ''
  session.desktop = false
  delete window.__TAURI__
})

/** A desktop window with the opener plugin (and the dialog, which makes it the desktop app). */
function desktopWindow() {
  const openUrl = vi.fn().mockResolvedValue(undefined)
  window.__TAURI__ = { dialog: { open: vi.fn() }, opener: { openUrl, revealItemInDir: vi.fn() } }
  return openUrl
}

describe('AboutVersion (#18)', () => {
  it('shows the version from the build and the mode', () => {
    session.version = '0.5.0'
    expect(mount(AboutVersion).get('[data-testid="about-version"]').text()).toBe('0.5.0')
    expect(mount(AboutVersion).get('[data-testid="about-mode"]').text()).toBe('Self-Host')
    session.mode = 'saas'
    expect(mount(AboutVersion).get('[data-testid="about-mode"]').text()).toBe('Cloud')
    session.mode = 'selfhost'
    session.demo = true
    expect(mount(AboutVersion).get('[data-testid="about-mode"]').text()).toBe('Demo')
    desktopWindow()
    expect(mount(AboutVersion).get('[data-testid="about-mode"]').text()).toBe('Desktop-App')
  })

  it('says "dev" for a build without a version', () => {
    expect(mount(AboutVersion).get('[data-testid="about-version"]').text()).toBe('dev')
  })

  it('links the source code; the desktop window opens it through the opener plugin', async () => {
    const browser = mount(AboutVersion)
    expect(browser.get('[data-testid="about-source"]').attributes('href')).toBe('https://github.com/billery-app/billery')
    const openUrl = desktopWindow()
    const desktop = mount(AboutVersion)
    await desktop.get('[data-testid="about-source"]').trigger('click')
    expect(openUrl).toHaveBeenCalledWith('https://github.com/billery-app/billery/')
  })

  it('loads the licence list only on request', async () => {
    const wrapper = mount(AboutVersion, { global: { stubs: { ThirdPartyLicenses: true } } })
    expect(wrapper.findComponent(ThirdPartyLicenses).exists()).toBe(false)
    await wrapper.get('[data-testid="about-show-licenses"]').trigger('click')
    expect(wrapper.findComponent(ThirdPartyLicenses).exists()).toBe(true)
  })
})

describe('ThirdPartyLicenses (#18)', () => {
  const backend = [
    { name: 'org.springframework:spring-core', version: '7.0.1', licenses: ['Apache-2.0'] },
    { name: 'serializer', version: '2.7', licenses: [] }
  ]
  const frontend = [{ name: 'vue', version: '3.5.0', licenses: ['MIT'] }]

  it('lists the server and the interface components, filtered by name or licence', async () => {
    const api = { backendComponents: vi.fn().mockResolvedValue(backend), frontendComponents: vi.fn().mockResolvedValue(frontend) }
    const wrapper = mount(ThirdPartyLicenses, { props: { api } })
    await flushPromises()
    expect(wrapper.get('[data-testid="licenses-backend"]').findAll('li')).toHaveLength(2)
    expect(wrapper.get('[data-testid="licenses-backend"]').text()).toContain('keine Angabe')
    expect(wrapper.get('[data-testid="licenses-frontend"]').text()).toContain('vue')

    await wrapper.get('[data-testid="licenses-filter"]').setValue('mit')
    expect(wrapper.get('[data-testid="licenses-backend"]').findAll('li')).toHaveLength(0)
    expect(wrapper.get('[data-testid="licenses-frontend"]').findAll('li')).toHaveLength(1)
    await wrapper.get('[data-testid="licenses-filter"]').setValue('SPRING')
    expect(wrapper.get('[data-testid="licenses-backend"]').findAll('li')).toHaveLength(1)
  })

  it('says so when one list cannot be read instead of showing it empty', async () => {
    const api = { backendComponents: vi.fn().mockRejectedValue(new Error('500')), frontendComponents: vi.fn().mockResolvedValue(frontend) }
    const wrapper = mount(ThirdPartyLicenses, { props: { api } })
    await flushPromises()
    expect(wrapper.find('[data-testid="licenses-backend"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('Diese Liste ist in dieser Version nicht enthalten.')
    expect(wrapper.get('[data-testid="licenses-frontend"]').findAll('li')).toHaveLength(1)
  })
})

/** @param {string | undefined} href @returns {URL | null} the parsed link, or null if it is none */
function parseUrl(href) {
  try {
    return new URL(href ?? '')
  } catch {
    return null
  }
}

/** @param {URL | null} url @returns {string} its pathname without trailing slashes */
function normalizedPath(url) {
  return (url?.pathname ?? '').replace(/\/+$/, '')
}

describe('HelpFaq (#18)', () => {
  const ids = wrapper => wrapper.findAll('details').map(item => item.attributes('data-testid'))

  it('answers the main questions; backups only where the installation backs up itself', () => {
    expect(ids(mount(HelpFaq))).toContain('faq-backup')
    session.mode = 'saas'
    expect(ids(mount(HelpFaq))).not.toContain('faq-backup')
    session.mode = 'selfhost'
    session.demo = true
    expect(ids(mount(HelpFaq))).not.toContain('faq-backup')
    expect(ids(mount(HelpFaq))).toContain('faq-issue')
  })

  it('links the user guide and the Verfahrensdokumentation on billery.de, not GitHub (#198, user docs)', async () => {
    const wrapper = mount(HelpFaq)
    expect(wrapper.find('[data-testid="faq-link-docs"]').exists()).toBe(false)
    const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))
    expect(hrefs.filter(href => href?.startsWith('https://github.com/'))).toEqual([])

    expect(wrapper.find('[data-testid="faq-link-guide"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="faq-link-procedure"]').exists()).toBe(true)
    const guide = wrapper.get('[data-testid="faq-link-guide"]').attributes('href')
    const procedure = wrapper.get('[data-testid="faq-link-procedure"]').attributes('href')
    expect(['https://billery.de/hilfe/', 'https://billery.de/en/help/']).toContain(guide)
    // The Verfahrensdokumentation is an article of its own: a hash or query on the guide page is not enough.
    const guideUrl = parseUrl(guide)
    const procedureUrl = parseUrl(procedure)
    expect(guideUrl?.origin).toBe('https://billery.de')
    expect(procedureUrl?.origin).toBe('https://billery.de')
    const guidePath = normalizedPath(guideUrl)
    const procedurePath = normalizedPath(procedureUrl)
    expect(procedurePath.startsWith('/hilfe/') || procedurePath.startsWith('/en/help/'), procedurePath).toBe(true)
    expect(procedurePath.split('/'), procedurePath).toContain('verfahrensdokumentation')
    expect(procedurePath).not.toBe(guidePath)

    const openUrl = desktopWindow()
    const desktop = mount(HelpFaq)
    await desktop.get('[data-testid="faq-link-guide"]').trigger('click')
    expect(openUrl).toHaveBeenCalledTimes(1)
    expect(openUrl).toHaveBeenNthCalledWith(1, guide)
    await desktop.get('[data-testid="faq-link-procedure"]').trigger('click')
    expect(openUrl).toHaveBeenCalledTimes(2)
    expect(openUrl).toHaveBeenNthCalledWith(2, procedure)
  })

  it('answers the backup question per mode: the desktop app and a self-host server differ (#198)', () => {
    const backupAnswer = () => {
      const wrapper = mount(HelpFaq)
      expect(wrapper.find('[data-testid="faq-backup"]').exists()).toBe(true)
      return wrapper.get('[data-testid="faq-backup"] p').text()
    }
    session.mode = 'selfhost'
    session.demo = false
    session.desktop = false
    const selfHost = backupAnswer()
    session.desktop = true
    desktopWindow()
    const desktop = backupAnswer()
    expect(desktop).not.toBe('')
    expect(selfHost).not.toBe('')
    expect(selfHost).not.toBe(desktop)
  })
})
