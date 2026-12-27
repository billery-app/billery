import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../services/platform/session.js'
import mailService from '../../services/api/mailService.js'
import NumberSchemeSettings from './NumberSchemeSettings.vue'
import DunningSettings from './DunningSettings.vue'
import MailSettings from './MailSettings.vue'
import SnippetSettings from './SnippetSettings.vue'
import RecurringSettings from './RecurringSettings.vue'
import CompanyImportSettings from './CompanyImportSettings.vue'
import GobdExportSettings from './GobdExportSettings.vue'
import CompanyExportSettings from './CompanyExportSettings.vue'
import RecurringDraftsBanner from '../shell/RecurringDraftsBanner.vue'
import LegalNotice from '../shell/LegalNotice.vue'

vi.mock('../../services/api/mailService.js', () => ({
  default: {
    settings: vi.fn(), accounts: vi.fn(), createAccount: vi.fn(), updateAccount: vi.fn(), deleteAccount: vi.fn(),
    makeDefault: vi.fn(), testAccount: vi.fn(), saveTemplates: vi.fn()
  }
}))
vi.mock('../../services/api/snippetService.ts', () => ({
  locations: ['documentNotes', 'lineDescription', 'freeText', 'mail'],
  default: {
    list: vi.fn(() => Promise.resolve({ items: [{ id: 1, name: 'Gruß', text: 'Hallo', documentNotes: true, lineDescription: false, freeText: false, mail: true }], hasNext: false })),
    save: vi.fn(),
    remove: vi.fn()
  }
}))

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
const button = (wrapper, scope, text) => wrapper.findAll(`${scope} button`).find(b => b.text().trim() === text)

async function render(component, props = {}) {
  const wrapper = mount(component, {
    attachTo: document.body,
    props,
    global: { stubs: { RouterLink: RouterLinkStub, VariableTextInput: true, RecurringPlanModal: true } }
  })
  await flushPromises()
  return wrapper
}

const YEAR = new Date().getFullYear()
const SCHEMES = [{ documentTypeId: 1, prefix: 'RE', pattern: '{präfix}-{jahr}-{nr:3}', yearly: true, year: YEAR, nextSequence: 8, nextNumber: `RE-${YEAR}-008` }]
const STAGES = [0, 1, 2].map(stage => ({ stage, fee: 0, days: 7, text: `Text ${stage}` }))
const PLAN = {
  id: 1, sourceInvoiceId: 11, sourceNumber: 'RE-2026-007', sourceDate: '2026-12-01', customerName: 'Max Kunde', intervalMonths: 1,
  startDate: '2027-01-01', endDate: null, nextDate: '2027-02-01', active: true, includeServicePeriod: true, unseenDrafts: 2
}
const PENDING = { required: true, pending: true, mayAccept: true, termsUrl: 'https://billery.example.com/agb', termsVersion: '2027-01', dpaUrl: '', dpaVersion: '' }
const TEMPLATES = { invoice: { subject: 'Rechnung', text: 'Guten Tag' }, credit_note: { subject: 'Storno', text: '' }, offer: { subject: 'Angebot', text: '' }, cost_calculation: { subject: 'KV', text: '' } }
const ACCOUNT = { id: 3, name: 'Rechnungen', host: 'smtp.firma.de', port: 587, security: 'STARTTLS', username: 'r', hasPassword: true, fromAddress: 'r@firma.de', fromName: 'Firma', isDefault: false }

async function checkNumbers(writable, label) {
  const wrapper = await render(NumberSchemeSettings, { api: { list: vi.fn().mockResolvedValue(SCHEMES), change: vi.fn() } })
  expect(wrapper.find('[data-testid="next-1"]').text(), `${label}: next number shown`).toBe(`RE-${YEAR}-008`)
  for (const field of ['prefix-1', 'pattern-1', 'yearly-1', 'sequence-1']) {
    expect(usable(wrapper, `[data-testid="${field}"]`), `${label}: ${field}`).toBe(writable)
  }
  const prefix = wrapper.find('[data-testid="prefix-1"]')
  if (prefix.exists()) await prefix.setValue('R')
  expect(usable(wrapper, '[data-testid="prefix-save"]'), `${label}: save a change`).toBe(writable)
  wrapper.unmount()
}

async function checkDunning(writable, label) {
  const wrapper = await render(DunningSettings, { api: { settings: vi.fn().mockResolvedValue(STAGES), saveSettings: vi.fn() } })
  expect(wrapper.find('[data-testid="dunning-settings-1"]').exists(), `${label}: stages shown`).toBe(true)
  expect(usable(wrapper, '#dunning-fee-1'), `${label}: dunning fee`).toBe(writable)
  expect(usable(wrapper, '#dunning-days-1'), `${label}: dunning days`).toBe(writable)
  expect(usable(wrapper, '[data-testid="dunning-settings-save"]'), `${label}: dunning save`).toBe(writable)
  wrapper.unmount()
}

async function checkMail(writable, label) {
  const accounts = await render(MailSettings, { section: 'accounts' })
  expect(accounts.find('[data-testid="mail-account-3"]').exists(), `${label}: account listed`).toBe(true)
  for (const text of ['Testmail', 'Bearbeiten', 'Als Standard', 'Löschen']) {
    expect(usableElement(button(accounts, '[data-testid="mail-account-3"]', text)), `${label}: account ${text}`).toBe(writable)
  }
  expect(usable(accounts, '#mail-name'), `${label}: account name`).toBe(writable)
  expect(usable(accounts, '#mail-host'), `${label}: account host`).toBe(writable)
  expect(usable(accounts, '[data-testid="mail-account-form"] button[type="submit"]'), `${label}: create account`).toBe(writable)
  accounts.unmount()

  const templates = await render(MailSettings, { section: 'templates' })
  expect(templates.text(), `${label}: mail templates shown`).toContain('Vorlagen')
  expect(usable(templates, '[data-testid="mail-template-form"] button[type="submit"]'), `${label}: save mail templates`).toBe(writable)
  templates.unmount()
}

async function checkSnippets(writable, label) {
  const wrapper = await render(SnippetSettings)
  expect(wrapper.text(), `${label}: snippet listed`).toContain('Gruß')
  expect(usableElement(button(wrapper, '', 'Neuer Textbaustein')), `${label}: new snippet`).toBe(writable)
  expect(usableElement(button(wrapper, '.actions', 'Bearbeiten')), `${label}: edit snippet`).toBe(writable)
  expect(usableElement(button(wrapper, '.actions', 'Löschen')), `${label}: delete snippet`).toBe(writable)
  wrapper.unmount()
}

async function checkRecurring(writable, label) {
  const wrapper = await render(RecurringSettings, { api: { list: vi.fn().mockResolvedValue([PLAN]), update: vi.fn(), remove: vi.fn() } })
  expect(wrapper.find('[data-testid="recurring-row"]').exists(), `${label}: plan listed`).toBe(true)
  expect(wrapper.find('[data-testid="recurring-row"]').text(), label).toContain('RE-2026-007')
  for (const id of ['recurring-new', 'recurring-toggle', 'recurring-delete', 'recurring-period-toggle']) {
    expect(usable(wrapper, `[data-testid="${id}"]`), `${label}: ${id}`).toBe(writable)
  }
  expect(usable(wrapper, '[data-testid="recurring-row"] select'), `${label}: interval`).toBe(writable)
  wrapper.unmount()
}

async function checkImportExport(writable, role, label) {
  const importer = await render(CompanyImportSettings, { api: { importFile: vi.fn() }, reload: vi.fn() })
  expect(usable(importer, '[data-testid="company-import-file"]'), `${label}: company import`).toBe(writable)
  importer.unmount()
  // exporting stays possible: the positive control of the read-only mode
  const gobd = await render(GobdExportSettings)
  expect(usable(gobd, '[data-testid="export-from"]'), `${label}: GoBD from`).toBe(true)
  expect(usable(gobd, '[data-testid="export-button"]'), `${label}: GoBD export`).toBe(true)
  gobd.unmount()
  const company = await render(CompanyExportSettings, { api: { download: vi.fn(), toFolder: vi.fn() } })
  expect(usable(company, '[data-testid="company-export-button"]'), `${label}: company export`).toBe(role === 'OWNER')
  company.unmount()
}

async function checkBanners(writable, role, label) {
  const api = { list: vi.fn().mockResolvedValue([PLAN]), markSeen: vi.fn().mockResolvedValue() }
  const banner = await render(RecurringDraftsBanner, { api })
  expect(usable(banner, '[data-testid="recurring-banner-dismiss"]'), `${label}: dismiss the drafts notice`).toBe(writable)
  banner.unmount()
  const legal = await render(LegalNotice, { api: { legalState: vi.fn().mockResolvedValue(PENDING), acceptLegal: vi.fn() } })
  expect(usable(legal, '[data-testid="legal-notice-accept"]'), `${label}: accept the terms`).toBe(writable && role === 'OWNER')
  legal.unmount()
}

describe('further settings in a closed or suspended company (#174)', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mailService.settings.mockResolvedValue({ passwordsStorable: true, restricted: false, templates: TEMPLATES })
    mailService.accounts.mockResolvedValue([ACCOUNT])
  })
  afterEach(() => {
    session.mode = 'selfhost'
    session.status = 'loading'
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it('shows numbering, dunning, mail, snippets and series read-only while exports stay available', async () => {
    for (const [status, role, writable] of CASES) {
      enter(status, role)
      const label = `${status} ${role}`
      await checkNumbers(writable, label)
      await checkDunning(writable, label)
      await checkMail(writable, label)
      await checkSnippets(writable, label)
      await checkRecurring(writable, label)
      await checkImportExport(writable, role, label)
      await checkBanners(writable, role, label)
    }
  })
})

describe('settings that check the role, per role in an active company (#168)', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mailService.settings.mockResolvedValue({ passwordsStorable: true, restricted: false, templates: TEMPLATES })
    mailService.accounts.mockResolvedValue([ACCOUNT])
  })
  afterEach(() => {
    session.mode = 'selfhost'
    session.status = 'loading'
    session.activeTenantId = null
    session.memberships = []
    document.body.innerHTML = ''
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['BOOKKEEPER', true],
    ['ACCOUNTANT', false],
    ['READER', false]
  ])('treats %s as a writing role only when it may write (%s)', async (role, writes) => {
    enter('ACTIVE', role)
    const label = `ACTIVE ${role}`
    await checkSnippets(writes, label)
    await checkRecurring(writes, label)
    await checkBanners(writes, role, label)
    const importer = await render(CompanyImportSettings, { api: { importFile: vi.fn() }, reload: vi.fn() })
    expect(usable(importer, '[data-testid="company-import-file"]'), `${label}: company import`).toBe(role === 'OWNER')
    importer.unmount()
    const company = await render(CompanyExportSettings, { api: { download: vi.fn(), toFolder: vi.fn() } })
    expect(usable(company, '[data-testid="company-export-button"]'), `${label}: company export`).toBe(role === 'OWNER')
    company.unmount()
  })
})
