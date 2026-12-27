import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { browserLanguage, shouldAskLanguage, shouldOfferOwner } from './firstRun.ts'
import { session } from '../../services/platform/session.js'

beforeEach(() => {
  session.mode = 'selfhost'
  session.demo = false
  session.status = 'ready'
  session.memberships = []
  session.activeTenantId = null
})

afterEach(() => {
  session.mode = 'selfhost'
  session.demo = false
  session.memberships = []
  session.activeTenantId = null
})

function owners(list: unknown[] | Error) {
  return {
    getOwners: list instanceof Error ? vi.fn().mockRejectedValue(list) : vi.fn().mockResolvedValue({ data: list })
  }
}

describe('the language question of the first start', () => {
  it('asks while no language is stored', () => {
    expect(shouldAskLanguage(false)).toBe(true)
    expect(shouldAskLanguage(true)).toBe(false)
  })

  it('never asks in the demo (its language is shared by every visitor) or before the app is ready', () => {
    session.demo = true
    expect(shouldAskLanguage(false)).toBe(false)
    session.demo = false
    session.status = 'no-tenant'
    expect(shouldAskLanguage(false)).toBe(false)
  })

  it('preselects the first browser language the app offers, English for any other', () => {
    expect(browserLanguage(['de-AT', 'en'])).toBe('de')
    expect(browserLanguage(['fr-FR', 'en-GB', 'de'])).toBe('en')
    expect(browserLanguage(['fr-FR', 'pl'])).toBe('en')
    expect(browserLanguage([])).toBe('en')
  })
})

describe('the company data offered after the tour', () => {
  it('are offered while there is no owner', async () => {
    expect(await shouldOfferOwner(owners([]))).toBe(true)
    expect(await shouldOfferOwner(owners([{ id: 1 }]))).toBe(false)
  })

  it('are not offered when the owners cannot be read or in the demo', async () => {
    expect(await shouldOfferOwner(owners(new Error('500')))).toBe(false)
    session.demo = true
    expect(await shouldOfferOwner(owners([]))).toBe(false)
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['BOOKKEEPER', false],
    ['ACCOUNTANT', false],
    ['READER', false]
  ])('in SaaS are offered to %s only when it manages the company profile (%s)', async (role, offered) => {
    session.mode = 'saas'
    session.activeTenantId = 7
    session.memberships = [{ tenantId: 7, tenantName: 'A', role }]
    expect(await shouldOfferOwner(owners([]))).toBe(offered)
  })
})
