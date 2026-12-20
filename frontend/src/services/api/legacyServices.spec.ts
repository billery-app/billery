import { AxiosError, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../platform/baseService.js'
import preferences from '../platform/preferencesService.js'
import updates from '../platform/updateService.js'
import about from './aboutService.js'
import catalog from './articleService.js'
import backups from './backupService.js'
import customers from './customerService.js'
import documents from './documentService.js'
import equipment from './equipmentService.js'
import exports from './exportService.js'
import feedback from './feedbackService.js'
import invoices from './invoiceService.js'
import mail, { splitAddresses } from './mailService.js'
import owners from './ownerService.js'
import search from './searchService.js'
import team from './teamService.js'
import templates from './templateService.js'
import { uploadLogo } from './uploadService.js'

/**
 * Characterisation of the legacy API services (#39, step 2): what goes over the wire and what the
 * caller gets back must not change when they are typed against `schema.d.ts`. The real `apiClient`
 * runs with its interceptors; only the transport is replaced.
 */

const ANSWER = { answer: 'body' }
// Made up and built at run time, so that the secret scan does not take it for a real token.
const TOKEN = { 'X-Desktop-Token': 'abcdef01'.repeat(2) }

let requests: InternalAxiosRequestConfig[] = []
let respond: AxiosAdapter
const originalAdapter = apiClient.defaults.adapter

beforeEach(() => {
  requests = []
  respond = async config => ({ data: ANSWER, status: 200, statusText: 'OK', headers: { 'x-test': '1' }, config })
  apiClient.defaults.adapter = config => {
    requests.push(config)
    return respond(config)
  }
  window.sessionStorage.setItem('billery.desktopToken', TOKEN['X-Desktop-Token'])
})

afterEach(() => {
  apiClient.defaults.adapter = originalAdapter
  window.sessionStorage.clear()
  vi.unstubAllGlobals()
})

/** The parts of the request a service decides on; a JSON body is read back from the wire text. */
function sent(config: InternalAxiosRequestConfig) {
  return {
    method: config.method,
    url: config.url,
    params: config.params,
    body: typeof config.data === 'string' ? JSON.parse(config.data) : config.data,
    responseType: config.responseType,
    token: config.headers.get('X-Desktop-Token') ?? undefined
  }
}

interface Expected {
  params?: Record<string, unknown>
  body?: unknown
  responseType?: string
  token?: string
}
/** name, call, `METHOD url`, the rest of the request */
type Case = [string, () => Promise<unknown>, string, Expected?]

const entry = { name: 'Eintrag', description: undefined, note: null }
const entryOnWire = { name: 'Eintrag', note: null }
const dates = { invoiceDate: '2026-01-02', dueDate: null }
const blob = { responseType: 'blob' }
const token = { token: TOKEN['X-Desktop-Token'] }
const page = { page: 0, size: 20, types: [1, 4], archived: false }

/** Services that hand on the whole axios answer. */
const RESPONSE_CASES: Case[] = [
  ['articles', () => catalog.getArticles(), 'get /articles'],
  ['article create', () => catalog.createArticle(entry), 'post /articles', { body: entryOnWire }],
  ['article update', () => catalog.updateArticle(3, entry), 'put /articles/3', { body: entryOnWire }],
  ['article delete', () => catalog.deleteArticle(3), 'delete /articles/3'],
  ['companions', () => catalog.getCompanions(['article:1', 'service:2']), 'get /catalog/companions', { params: { items: 'article:1,service:2' } }],
  ['price adjustment', () => catalog.adjustPrices({ articleIds: [1], serviceIds: [], percent: 2.5, rounding: 'CENT', apply: false }), 'post /catalog/price-adjustment',
    { body: { articleIds: [1], serviceIds: [], percent: 2.5, rounding: 'CENT', apply: false } }],
  ['services', () => catalog.getServices(), 'get /services'],
  ['service create', () => catalog.createService(entry), 'post /services', { body: entryOnWire }],
  ['service update', () => catalog.updateService(4, entry), 'put /services/4', { body: entryOnWire }],
  ['service delete', () => catalog.deleteService(4), 'delete /services/4'],

  ['backup status', () => backups.getStatus(), 'get /desktop/backups', token],
  ['backup settings keep the password', () => backups.updateSettings({ keep: 3, password: null }), 'put /desktop/backups/settings', { body: { keep: 3, password: null }, ...token }],
  ['backup settings remove the password', () => backups.updateSettings({ password: '' }), 'put /desktop/backups/settings', { body: { password: '' }, ...token }],
  ['backup now', () => backups.backupNow(), 'post /desktop/backups', { body: null, ...token }],
  ['backup restore, defaults', () => backups.restore('a.zip', ''), 'post /desktop/backups/restore', { body: { name: 'a.zip', password: null, confirmLoss: false }, ...token }],
  ['backup restore, confirmed', () => backups.restore('a.zip', 'pw', true), 'post /desktop/backups/restore', { body: { name: 'a.zip', password: 'pw', confirmLoss: true }, ...token }],
  ['backup restore withdrawn', () => backups.cancelRestore(), 'delete /desktop/backups/restore', token],

  ['customer page, defaults', () => customers.getCustomerPage({ page: 0, size: 20, q: '' }), 'get /customers/page', { params: { page: 0, size: 20, sort: 'id' } }],
  ['customer page, searched', () => customers.getCustomerPage({ page: 1, size: 5, q: 'Ab', sort: 'name' }), 'get /customers/page', { params: { page: 1, size: 5, sort: 'name', q: 'Ab' } }],
  ['customer', () => customers.getCustomer(2), 'get /customers/2'],
  ['customer documents', () => customers.getDocuments(2, 'offers', 1, 10), 'get /customers/2/documents', { params: { tab: 'offers', page: 1, size: 10 } }],
  ['customer items, defaults', () => customers.getItems(2), 'get /customers/2/items', { params: { q: undefined, page: 0, size: 20 } }],
  ['customer items, searched', () => customers.getItems(2, { q: 'Ab', page: 2, size: 5 }), 'get /customers/2/items', { params: { q: 'Ab', page: 2, size: 5 } }],
  ['last prices', () => customers.getLastPrices(2, ['service:7', 'article:1']), 'get /customers/2/last-prices', { params: { items: 'service:7,article:1' } }],
  ['customer summary', () => customers.getSummary(2), 'get /customers/2/summary'],
  ['customer create', () => customers.createCustomer(entry), 'post /customers', { body: entryOnWire }],
  ['customer update', () => customers.updateCustomer(2, entry), 'put /customers/2', { body: entryOnWire }],
  ['customer delete', () => customers.deleteCustomer(2), 'delete /customers/2'],

  ['template export', () => documents.exportTemplate(6, 'odt', { text: ['content'] }), 'post /templates/6/export', { body: { format: 'odt', textFields: { text: ['content'] } }, ...blob }],

  ['equipment', () => equipment.getAll(), 'get /equipment'],
  ['equipment create', () => equipment.create(entry), 'post /equipment', { body: entryOnWire }],
  ['equipment update', () => equipment.update(8, entry), 'put /equipment/8', { body: entryOnWire }],
  ['equipment delete', () => equipment.delete(8), 'delete /equipment/8'],
  ['equipment summary', () => equipment.getSummary(), 'get /equipment/summary'],
  ['equipment usage', () => equipment.getUsage(8), 'get /equipment/8/usage'],

  ['GoBD export', () => exports.gobdExport('2026-01-01', '2026-12-31', true), 'get /export/gobd', { params: { from: '2026-01-01', to: '2026-12-31', documents: true }, ...blob }],
  ['GoBD export to a folder', () => exports.gobdExportToFolder('2026-01-01', '2026-12-31', false, '/tmp/x'), 'post /desktop/export/gobd',
    { body: { from: '2026-01-01', to: '2026-12-31', documents: false, directory: '/tmp/x' }, ...token }],

  ['document page, only what is set', () => invoices.getInvoicePage({ ...page, year: '', from: '', to: '', q: '', status: '' }), 'get /invoices/page', { params: { page: 0, size: 20, types: '1,4', archived: false } }],
  ['document page, every filter', () => invoices.getInvoicePage({ ...page, includeArchived: true, year: 2026, from: '2026-01-01', to: '2026-02-01', q: 'RE', status: 'open' }), 'get /invoices/page',
    { params: { page: 0, size: 20, types: '1,4', archived: false, includeArchived: true, year: 2026, from: '2026-01-01', to: '2026-02-01', q: 'RE', status: 'open' } }],
  ['next number of an invoice', () => invoices.getNextInvoiceNumber(), 'get /invoices/next-number', { params: { documentTypeId: 1 } }],
  ['next number of a type', () => invoices.getNextInvoiceNumber(3), 'get /invoices/next-number', { params: { documentTypeId: 3 } }],
  ['document', () => invoices.getInvoice(9), 'get /invoices/9'],
  ['document convert', () => invoices.convertDocument(9, dates), 'post /invoices/9/convert', { body: dates }],
  ['document revise', () => invoices.reviseDocument(9, { notes: 'x', workStartDate: null, workEndDate: null }), 'post /invoices/9/revise', { body: { notes: 'x', workStartDate: null, workEndDate: null } }],
  ['document create', () => invoices.createInvoice({ notes: 'x', workStartDate: null, workEndDate: null }), 'post /invoices', { body: { notes: 'x', workStartDate: null, workEndDate: null } }],
  ['document update', () => invoices.updateInvoice(9, { notes: 'x' }), 'put /invoices/9', { body: { notes: 'x' } }],
  ['document clone', () => invoices.cloneInvoice(9, dates), 'post /invoices/9/clone', { body: dates }],
  ['statistics', () => invoices.getStatistics('2026-01-01', '2026-12-31'), 'get /invoices/statistics', { params: { from: '2026-01-01', to: '2026-12-31' } }],
  ['document delete', () => invoices.deleteInvoice(9), 'delete /invoices/9'],
  ['status', () => invoices.updateInvoiceStatus(9, 2), 'patch /invoices/9/status', { body: { documentStatusId: 2 } }],
  ['status with a payment date', () => invoices.updateInvoiceStatus(9, 3, { paymentDate: '2026-01-05' }), 'patch /invoices/9/status', { body: { documentStatusId: 3, paymentDate: '2026-01-05' } }],
  ['cancel', () => invoices.cancelInvoice(9), 'post /invoices/9/cancel'],
  ['payments', () => invoices.getPayments(9), 'get /invoices/9/payments'],
  ['payment', () => invoices.recordPayment(9, { amount: 12.5, paymentDate: '2026-01-05' }), 'post /invoices/9/payments', { body: { amount: 12.5, paymentDate: '2026-01-05' } }],
  ['full payment', () => invoices.recordFullPayment(9, '2026-01-05'), 'post /invoices/9/payments/full', { body: { paymentDate: '2026-01-05' } }],
  ['payment reversal', () => invoices.reversePayment(9, 5), 'post /invoices/9/payments/5/reverse'],
  ['XRechnung', () => invoices.downloadXRechnung(9), 'get /invoices/9/xrechnung', blob],
  ['XRechnung check', () => invoices.checkXRechnung(9), 'get /invoices/9/xrechnung/check'],
  ['history', () => invoices.getHistory(9), 'get /invoices/9/history'],
  ['PDF', () => invoices.downloadInvoicePdf(9), 'get /invoices/9/pdf', blob],
  ['document export', () => invoices.exportDocument(9, 'docx'), 'get /invoices/9/export', { params: { format: 'docx' }, ...blob }],
  ['archive', () => invoices.archiveInvoice(9), 'post /invoices/9/archive'],
  ['unarchive', () => invoices.unarchiveInvoice(9), 'post /invoices/9/unarchive'],

  ['mail account delete', () => mail.deleteAccount(2), 'delete /mail/accounts/2'],
  ['mail account default', () => mail.makeDefault(2), 'post /mail/accounts/2/default'],
  ['mail account test', () => mail.testAccount(2), 'post /mail/accounts/2/test'],

  ['owners', () => owners.getOwners(), 'get /owners'],
  ['primary owner', () => owners.getPrimaryOwner(), 'get /owners/primary'],
  ['owner create', () => owners.createOwner(entry), 'post /owners', { body: entryOnWire }],
  ['owner update', () => owners.updateOwner(1, entry), 'put /owners/1', { body: entryOnWire }],
  ['owner delete', () => owners.deleteOwner(1), 'delete /owners/1'],

  ['search', () => search.search('Müller & Co'), 'get /search', { params: { q: 'Müller & Co' } }],

  ['member role', () => team.changeRole('u1', 'ADMIN'), 'put /tenant/members/u1', { body: { role: 'ADMIN' } }],
  ['member removal', () => team.removeMember('u1'), 'delete /tenant/members/u1'],
  ['invitation withdrawn', () => team.revokeInvitation('i1'), 'delete /tenant/invitations/i1'],
  ['tenant close', () => team.closeTenant(), 'post /tenant/close'],

  ['templates', () => templates.getTemplates(), 'get /templates', { params: {} }],
  ['templates with clones', () => templates.getTemplates({ includeDocumentSpecific: true }), 'get /templates', { params: { includeDocumentSpecific: true } }],
  ['template', () => templates.getTemplate(6), 'get /templates/6'],
  ['templates by type', () => templates.getTemplatesByDocumentType(1), 'get /templates/by-type/1'],
  ['default template', () => templates.getDefaultTemplate(1), 'get /templates/default/1'],
  ['template create', () => templates.createTemplate(entry), 'post /templates', { body: entryOnWire }],
  ['template update', () => templates.updateTemplate(6, entry), 'put /templates/6', { body: entryOnWire }],
  ['template delete', () => templates.deleteTemplate(6), 'delete /templates/6'],
  ['template preview, sample', () => templates.previewPdf({ name: 'x' }), 'post /templates/preview', { body: { templateData: { name: 'x' }, invoiceId: null }, ...blob }],
  ['template preview, document', () => templates.previewPdf({ name: 'x' }, 9), 'post /templates/preview', { body: { templateData: { name: 'x' }, invoiceId: 9 }, ...blob }],
  ['template default', () => templates.setTemplateAsDefault(6), 'post /templates/6/set-default'],
  ['template clone, source only', () => templates.cloneForDocument(9, null), 'post /templates/from-document/9', { body: { sourceTemplateId: null } }],
  ['template clone, edited', () => templates.cloneForDocument(9, 6, { name: 'x' }), 'post /templates/from-document/9', { body: { sourceTemplateId: 6, templateData: { name: 'x' } } }]
]

/** Services that unwrap the body. */
const DATA_CASES: Case[] = [
  ['demo feedback state', () => feedback.state(), 'get /demo/feedback'],
  ['mail settings', () => mail.settings(), 'get /mail/settings'],
  ['mail templates', () => mail.saveTemplates({ invoice: { subject: 's', text: 't' } }), 'put /mail/templates', { body: { invoice: { subject: 's', text: 't' } } }],
  ['mail accounts', () => mail.accounts(), 'get /mail/accounts'],
  ['mail account create', () => mail.createAccount({ name: 'Büro', password: null }), 'post /mail/accounts', { body: { name: 'Büro', password: null } }],
  ['mail account update', () => mail.updateAccount(2, { name: 'Büro', password: '' }), 'put /mail/accounts/2', { body: { name: 'Büro', password: '' } }],
  ['mail draft', () => mail.draft(9), 'get /invoices/9/mail'],
  ['mail send', () => mail.send(9, { to: ['a@example.org'], issue: true }), 'post /invoices/9/mail', { body: { to: ['a@example.org'], issue: true } }],
  ['tenant create, nothing accepted', () => team.createTenant('Firma'), 'post /tenants', { body: { name: 'Firma', termsVersion: null, dpaVersion: null } }],
  ['tenant create, accepted', () => team.createTenant('Firma', { termsVersion: '1', dpaVersion: '2' }), 'post /tenants', { body: { name: 'Firma', termsVersion: '1', dpaVersion: '2' } }],
  ['legal state', () => team.legalState(), 'get /tenant/legal'],
  ['legal acceptance', () => team.acceptLegal({ termsVersion: '1', dpaVersion: '2' }), 'post /tenant/legal/accept', { body: { termsVersion: '1', dpaVersion: '2' } }],
  ['invitation accepted', () => team.acceptInvitation('i1'), 'post /invitations/i1/accept'],
  ['members', () => team.members(), 'get /tenant/members'],
  ['audit log', () => team.auditLog(), 'get /tenant/audit'],
  ['invitations', () => team.invitations(), 'get /tenant/invitations'],
  ['invite', () => team.invite('a@example.org', 'READER'), 'post /tenant/invitations', { body: { email: 'a@example.org', role: 'READER' } }],
  ['updates', () => updates.get(), 'get /updates', { params: {} }],
  ['updates, asked now', () => updates.get(true), 'get /updates', { params: { refresh: true } }],
  ['update check switch', () => updates.setEnabled(false), 'put /updates', { body: { enabled: false } }],
  ['preferences', () => preferences.get(), 'get /preferences'],
  ['language', () => preferences.setLanguage('en'), 'put /preferences', { body: { language: 'en' } }],
  ['tour seen', () => preferences.setTourSeen(true), 'put /preferences', { body: { tourSeen: true } }]
]

function expectRequest(request: string, expected: Expected = {}) {
  expect(requests).toHaveLength(1)
  const [method, url] = request.split(' ')
  // strict: a parameter sent as `undefined` is not the same request description as none
  expect(sent(requests[0])).toStrictEqual({
    method, url, params: undefined, body: undefined, responseType: undefined, token: undefined, ...expected
  })
}

describe('requests and answers of the legacy services (#39)', () => {
  it.each(RESPONSE_CASES)('%s: hands on the axios answer', async (_name, call, request, expected) => {
    const answer = await call()
    expectRequest(request, expected)
    expect(answer).toMatchObject({ status: 200, headers: { 'x-test': '1' } })
    expect((answer as { data: unknown }).data).toBe(ANSWER)
  })

  it.each(DATA_CASES)('%s: hands on the body', async (_name, call, request, expected) => {
    expect(await call()).toBe(ANSWER)
    expectRequest(request, expected)
  })

  it.each([...RESPONSE_CASES, ...DATA_CASES])('%s: rejects with the error of the request', async (_name, call) => {
    let refusal: AxiosError | undefined
    respond = async config => {
      refusal = new AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, {
        data: { message: 'Vom Server' }, status: 409, statusText: 'Conflict', headers: {}, config
      })
      throw refusal
    }
    const caught = await call().catch((error: unknown) => error)
    expect(caught).toBe(refusal)
    expect(caught).toMatchObject({ message: 'Vom Server', response: { status: 409 } })
  })

  it('sends demo feedback and answers nothing', async () => {
    const message = { message: 'Hallo', category: null, email: '', page: '/x', language: 'de', website: '' }
    expect(await feedback.send(message)).toBeUndefined()
    expectRequest('post /demo/feedback', { body: message })
  })

  it('splits typed recipients', () => {
    expect(splitAddresses(' a@x.de, b@x.de;c@x.de\nd@x.de ;')).toEqual(['a@x.de', 'b@x.de', 'c@x.de', 'd@x.de'])
    expect(splitAddresses('')).toEqual([])
  })
})

describe('component lists of the about page', () => {
  const components = [{ name: 'vue', version: '3', licenses: ['MIT'] }]

  it('takes the backend components out of the answer', async () => {
    respond = async config => ({ data: { components }, status: 200, statusText: 'OK', headers: {}, config })
    expect(await about.backendComponents()).toBe(components)
    expectRequest('get /about/licenses')
  })

  it('reads the list of the build and treats a missing or odd one as empty', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => ({ components }) })
    expect(await about.frontendComponents()).toBe(components)
    expect(fetchMock).toHaveBeenCalledWith('/third-party-licenses.json')
    fetchMock.mockResolvedValueOnce({ ok: false })
    expect(await about.frontendComponents()).toEqual([])
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => null })
    expect(await about.frontendComponents()).toEqual([])
    fetchMock.mockResolvedValueOnce({ ok: true, json: async () => ({ components: 'x' }) })
    expect(await about.frontendComponents()).toEqual([])
    expect(requests).toEqual([])
  })
})

describe('downloads', () => {
  it.each<[string, () => Promise<{ data: Blob }>]>([
    ['PDF', () => invoices.downloadInvoicePdf(9)],
    ['XRechnung', () => invoices.downloadXRechnung(9)],
    ['document export', () => invoices.exportDocument(9, 'odt')],
    ['GoBD export', () => exports.gobdExport('2026-01-01', '2026-12-31', false)],
    ['template export', () => documents.exportTemplate(6, 'docx', {})],
    ['template preview', () => templates.previewPdf({})]
  ])('%s: hands on the file and reads the message out of a refused one', async (_name, call) => {
    const file = new Blob(['%PDF'], { type: 'application/pdf' })
    respond = async config => ({ data: file, status: 200, statusText: 'OK', headers: {}, config })
    expect((await call()).data).toBe(file)

    const body = new Blob([JSON.stringify({ message: 'Keine Vorlage' })], { type: 'application/json' })
    // jsdom's Blob has no text(); browsers have
    if (!body.text) Object.defineProperty(body, 'text', { value: async () => JSON.stringify({ message: 'Keine Vorlage' }) })
    respond = async config => {
      throw new AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, { data: body, status: 404, statusText: '', headers: {}, config })
    }
    await expect(call()).rejects.toMatchObject({ message: 'Keine Vorlage', response: { status: 404, data: body } })
  })
})

describe('uploads', () => {
  const file = new File(['inhalt'], 'datei.docx')

  function expectFile(url: string) {
    expect(requests).toHaveLength(1)
    expect(requests[0]).toMatchObject({ method: 'post', url })
    const form = requests[0].data as FormData
    expect(form).toBeInstanceOf(FormData)
    expect([...form.keys()]).toEqual(['file'])
    expect(form.get('file')).toMatchObject({ name: 'datei.docx', size: 6 })
  }

  it('sends a document to import as form data', async () => {
    expect((await documents.importDocument(file)).data).toBe(ANSWER)
    expectFile('/documents/import')
  })

  it('sends a logo as form data and answers its address', async () => {
    respond = async config => ({ data: { url: '/uploads/logo.png' }, status: 200, statusText: 'OK', headers: {}, config })
    expect(await uploadLogo(file)).toBe('/uploads/logo.png')
    expectFile('/upload')
  })

  it('wraps a refused logo in a translated message and keeps the cause', async () => {
    let refusal: AxiosError | undefined
    respond = async config => {
      refusal = new AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, { data: { message: 'Zu groß' }, status: 413, statusText: '', headers: {}, config })
      throw refusal
    }
    const error = await uploadLogo(file).catch((caught: unknown) => caught) as Error
    expect(error).toBeInstanceOf(Error)
    expect(error).not.toBe(refusal)
    expect(error.message).toContain('Zu groß')
    expect(error.message).not.toBe('Zu groß')
    expect(error.cause).toBe(refusal)
  })
})
