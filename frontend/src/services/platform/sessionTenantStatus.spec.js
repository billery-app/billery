import { afterEach, describe, expect, it } from 'vitest'
import * as sessionModule from './session.js'

const { session } = sessionModule

/** The role-independent check (#174), next to `canWrite()` of #168; absent before the fix. */
function tenantWritable() {
  expect(typeof sessionModule.tenantWritable).toBe('function')
  return sessionModule.tenantWritable()
}

afterEach(() => {
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
})

describe('tenantWritable: the active company is writable only while it is active (#174)', () => {
  it('follows the status of the active membership for every role and on a tenant switch', () => {
    // self-host and desktop know no company status: always writable
    expect(tenantWritable()).toBe(true)

    session.mode = 'saas'
    session.activeTenantId = 1
    for (const role of ['READER', 'ACCOUNTANT', 'OWNER']) {
      session.memberships = [{ tenantId: 1, tenantName: 'Eins', role, status: 'ACTIVE' }]
      expect(tenantWritable(), `${role} ACTIVE`).toBe(true)
      for (const status of ['CLOSED', 'SUSPENDED']) {
        session.memberships = [{ tenantId: 1, tenantName: 'Eins', role, status }]
        expect(tenantWritable(), `${role} ${status}`).toBe(false)
      }
    }

    session.memberships = [
      { tenantId: 1, tenantName: 'Eins', role: 'OWNER', status: 'ACTIVE' },
      { tenantId: 2, tenantName: 'Zwei', role: 'OWNER', status: 'CLOSED' }
    ]
    session.activeTenantId = 1
    expect(tenantWritable(), 'active company').toBe(true)
    session.activeTenantId = 2
    expect(tenantWritable(), 'closed company').toBe(false)
    session.activeTenantId = 1
    expect(tenantWritable(), 'back in the active company').toBe(true)
  })
})
