import { describe, it, expect, afterEach } from 'vitest'
import { createAppRouter } from './index.js'
import { session } from '../services/platform/session.js'

describe('createAppRouter', () => {
  afterEach(() => window.history.replaceState(null, '', '/'))

  it('starts at the address of the moment it is created, not of the import (sign-in callback)', async () => {
    window.history.replaceState(null, '', '/auth/callback?code=abc&state=def')
    // initAuth completes the sign-in and replaces the callback URL before the router is created
    window.history.replaceState(null, '', '/customers')
    const router = createAppRouter()
    await router.push(router.options.history.location)
    expect(router.currentRoute.value.path).toBe('/customers')
  })

  it('sends an unknown address to the dashboard instead of an empty page', async () => {
    const router = createAppRouter()
    await router.push('/auth/callback?code=abc')
    expect(router.currentRoute.value.path).toBe('/')
  })

  describe('settings sub-pages', () => {
    afterEach(() => {
      session.mode = 'selfhost'
      session.memberships = []
      session.activeTenantId = null
      session.desktop = false
      session.demo = false
      session.legal.privacyUrl = ''
    })

    it('opens an area that applies and keeps the navigation on Einstellungen', async () => {
      const router = createAppRouter()
      await router.push('/settings/export')
      expect(router.currentRoute.value.path).toBe('/settings/export')
      expect(router.currentRoute.value.matched[0].path).toBe('/settings')
      for (const path of ['/owners', '/templates']) {
        await router.push(path)
        expect(router.currentRoute.value.meta.settings).toBe(true)
      }
    })

    it('leads back to the overview from an area that does not apply', async () => {
      const router = createAppRouter()
      await router.push('/settings/team') // self-hosted: no team
      expect(router.currentRoute.value.path).toBe('/settings')
      await router.push('/settings/backup') // not the desktop app
      expect(router.currentRoute.value.path).toBe('/settings')
    })

    it.each(['OWNER', 'ADMIN', 'ACCOUNTANT', 'READER'])('preserves direct links for SaaS %s', async role => {
      session.mode = 'saas'
      session.activeTenantId = 1
      session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role }]
      const router = createAppRouter()
      for (const id of ['account', 'language', 'help', 'recurring', 'snippets', 'export']) {
        await router.push(`/settings/${id}`)
        expect(router.currentRoute.value.path).toBe(`/settings/${id}`)
      }
      for (const id of ['team', 'mail', 'numbers', 'reminders']) {
        await router.push(`/settings/${id}`)
        expect(router.currentRoute.value.path).toBe(['OWNER', 'ADMIN'].includes(role) ? `/settings/${id}` : '/settings')
      }
      for (const id of ['backup', 'updates']) {
        await router.push(`/settings/${id}`)
        expect(router.currentRoute.value.path).toBe('/settings')
      }
    })

    it('keeps the app links available according to mode and operator configuration', async () => {
      const router = createAppRouter()
      for (const id of ['language', 'updates', 'help', 'mail']) {
        await router.push(`/settings/${id}`)
        expect(router.currentRoute.value.path).toBe(`/settings/${id}`)
      }
      await router.push('/settings/legal')
      expect(router.currentRoute.value.path).toBe('/settings')
      session.legal.privacyUrl = 'https://example.com/privacy'
      await router.push('/settings/legal')
      expect(router.currentRoute.value.path).toBe('/settings/legal')
      session.demo = true
      await router.push('/settings/updates')
      expect(router.currentRoute.value.path).toBe('/settings')
      await router.push('/settings/language')
      expect(router.currentRoute.value.path).toBe('/settings/language')
    })

    it('redirects group links to their first permitted tab and falls back on restricted or unknown groups', async () => {
      session.mode = 'saas'
      session.activeTenantId = 1
      session.memberships = [{ tenantId: 1, tenantName: 'Eins GmbH', role: 'READER' }]
      const router = createAppRouter()
      for (const id of ['mail', 'unknown']) {
        await router.push('/settings/group/' + id)
        expect(router.currentRoute.value.path).toBe('/settings')
      }
      await router.push('/settings/group/documents')
      expect(router.currentRoute.value.path).toBe('/templates')
      await router.push('/settings/group/app')
      expect(router.currentRoute.value.path).toBe('/settings/language')
    })

    it('opens the backup in the desktop app', async () => {
      session.desktop = true
      const router = createAppRouter()
      await router.push('/settings/backup')
      expect(router.currentRoute.value.path).toBe('/settings/backup')
    })
  })
})
