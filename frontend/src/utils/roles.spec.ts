import { afterEach, describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import * as roles from './roles.ts'
import { session } from '../services/platform/session.js'
import { applyLanguage } from '../i18n/index.js'

/**
 * The SaaS roles (#168): five roles, one capability mapping. The backend reads the same fixture
 * (`RoleTest`), so both sides give every role the same capabilities.
 */
interface Parity {
  roles: string[]
  capabilities: Record<string, string[]>
  manageable: Record<string, string[]>
}

// Vitest runs from frontend/ (see useDocumentType.spec.js).
const fixture: Parity = JSON.parse(readFileSync(
  resolve(process.cwd(), '../backend/src/test/resources/role-parity/capabilities.json'),
  'utf8'
))

type Helper = (...args: unknown[]) => unknown
/** An export of roles.ts by name, asserted to be a function (it may not exist yet). */
function helper(name: string): Helper {
  const value = (roles as Record<string, unknown>)[name]
  expect(typeof value, `roles.ts exports ${name}()`).toBe('function')
  return value as Helper
}

function saasAs(role: string) {
  session.mode = 'saas'
  session.memberships = [{ tenantId: 1, tenantName: 'Eins', role }]
  session.activeTenantId = 1
}

afterEach(() => {
  applyLanguage('de')
  session.mode = 'selfhost'
  session.memberships = []
  session.activeTenantId = null
})

describe('role names', () => {
  it.each([
    ['OWNER', 'Inhaber', 'Owner'],
    ['ADMIN', 'Administrator', 'Administrator'],
    ['BOOKKEEPER', 'Buchhaltung', 'Bookkeeping'],
    ['ACCOUNTANT', 'Steuerberatung', 'Tax adviser'],
    ['READER', 'Leser', 'Reader']
  ])('names %s in German and English', (role, german, english) => {
    expect(roles.roleLabel(role)).toBe(german)
    applyLanguage('en')
    expect(roles.roleLabel(role)).toBe(english)
  })
})

describe('the capability mapping', () => {
  it.each(fixture.roles)('gives %s exactly the capabilities of the backend', role => {
    const capabilitiesOf = helper('capabilitiesOf')
    const actual = [...(capabilitiesOf(role) as Iterable<string>)].sort()
    expect(actual).toEqual([...fixture.capabilities[role]].sort())
  })

  it.each(fixture.roles)('lets %s hand out exactly the roles the backend allows', role => {
    expect(roles.manageableRoles(role)).toEqual(fixture.manageable[role])
  })

  it('lets nobody without a role hand out a role', () => {
    expect(roles.manageableRoles(null)).toEqual([])
  })
})

describe('the helpers for the acting role', () => {
  it.each([
    ['OWNER', true, true, true],
    ['ADMIN', true, true, true],
    ['BOOKKEEPER', true, false, true],
    ['ACCOUNTANT', false, false, true],
    ['READER', false, false, false]
  ])('SaaS %s: may write %s, may manage %s, may export the GoBD data %s', (role, write, manage, gobd) => {
    const canWrite = helper('canWrite')
    const canManage = helper('canManage')
    const canExportGobd = helper('canExportGobd')
    saasAs(role)
    expect(canWrite()).toBe(write)
    expect(canManage()).toBe(manage)
    expect(canExportGobd()).toBe(gobd)
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['BOOKKEEPER', false],
    ['ACCOUNTANT', true],
    ['READER', false]
  ])('SaaS %s: may download the tax audit package %s', (role, allowed) => {
    const canExportAuditPackage = helper('canExportAuditPackage')
    expect(canExportAuditPackage(), 'self-host and desktop').toBe(true)
    saasAs(role)
    expect(canExportAuditPackage()).toBe(allowed)
  })

  it('allows everything to the one user of self-host and desktop', () => {
    const canWrite = helper('canWrite')
    const canManage = helper('canManage')
    const canExportGobd = helper('canExportGobd')
    expect(canWrite()).toBe(true)
    expect(canManage()).toBe(true)
    expect(canExportGobd()).toBe(true)
  })

  it('allows nothing to a SaaS user without a role in the active company', () => {
    const canWrite = helper('canWrite')
    const canExportGobd = helper('canExportGobd')
    session.mode = 'saas'
    session.memberships = []
    session.activeTenantId = 1
    expect(canWrite()).toBe(false)
    expect(canExportGobd()).toBe(false)
  })
})

/**
 * No component or service compares role names for a permission: they ask the helpers above. Reading
 * or storing a role as data (a picker's default, a label) stays allowed.
 */
describe('role decisions live in utils/roles.ts only', () => {
  const sources = import.meta.glob(['../**/*.{vue,js,ts}', '!../**/*.spec.*', '!../**/*.d.ts'], {
    query: '?raw', import: 'default', eager: true
  }) as Record<string, string>
  const ROLE = "'(?:OWNER|ADMIN|BOOKKEEPER|ACCOUNTANT|READER)'"
  const DECISIONS = [
    new RegExp(`[!=]==\\s*${ROLE}`),
    new RegExp(`${ROLE}\\s*[!=]==`),
    /\.includes\(\s*activeRole\b/,
    /activeRole\(\)\s*[!=]==/
  ]

  it('finds role comparisons nowhere else', () => {
    const offenders: string[] = []
    for (const [path, source] of Object.entries(sources)) {
      if (path.endsWith('/utils/roles.ts')) continue
      source.split('\n').forEach((line, index) => {
        if (DECISIONS.some(pattern => pattern.test(line))) offenders.push(`${path}:${index + 1}: ${line.trim()}`)
      })
    }
    expect(Object.keys(sources).length).toBeGreaterThan(100)
    expect(offenders).toEqual([])
  })
})
