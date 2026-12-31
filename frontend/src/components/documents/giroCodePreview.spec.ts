import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { ref } from 'vue'
import { AxiosError, type AxiosAdapter, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios'
import DocumentLayoutSection from './DocumentLayoutSection.vue'
import TemplateEditor from '../editor/TemplateEditor.vue'
import { useTemplatePreview } from '../editor/useTemplatePreview.ts'
import { apiClient } from '../../services/platform/baseService.js'
import { formFromTemplate, type TemplateForm } from '../../utils/template/templateForm.ts'
import { createBlock, normalizeBlocks } from '../../utils/template/blockModel.ts'
import { getBlockByType } from '../../utils/template/blockRegistry.ts'
import type { LiveData } from '../../utils/template/previewData.ts'
import type { components } from '../../api/schema'
import type { Owner } from '../../api/types.js'

/**
 * GiroCode in the editor preview (#141): the QR image is drawn once, by Java. "Anpassen…" of a
 * document loads it with the rest of the document's preview data from
 * `GET /api/invoices/{id}/girocode` (`{ image: 'data:image/png;base64,…' }`, or `{ image: null }`
 * when the document gets no code) and the payment block shows exactly that image when its option
 * "GiroCode" is on. Everything between the HTTP transport and the preview HTML is the real code:
 * services, `DocumentLayoutSection`, the editor's form and `useTemplatePreview`.
 */

type Invoice = components['schemas']['InvoiceDto']
type Customer = components['schemas']['CustomerDto']
type Template = components['schemas']['InvoiceTemplateDto']

/** Stands for the PNG Java renders; the SPA never draws a QR code itself. */
const JAVA_PNG =
  'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=='

const customer = { id: 1, firstName: 'Bob', lastName: 'Baumeister', email: 'bob@example.de' } as unknown as Customer

/** An issued invoice of 119 € with one line, as `GET /api/invoices/{id}` returns it. */
const invoice = {
  id: 7,
  customerId: 1,
  documentTypeId: 1,
  documentStatusId: 2,
  templateId: null,
  invoiceNumber: 'RE-2026-0042',
  invoiceDate: '2026-10-18',
  dueDate: '2026-11-01',
  taxTreatment: 'STANDARD',
  netAmount: 100,
  grossAmount: 119,
  vatGroups: [{ ratePercent: 19, net: 100, tax: 19 }],
  items: [
    { itemType: 'service', itemName: 'Dachreparatur', quantity: 1, unit: 'Std.', unitPrice: 100, totalPrice: 100, taxRate: 19, children: [] }
  ]
} as unknown as Invoice

const owner = {
  id: 1,
  companyName: 'Muster Handwerk GmbH',
  street: 'Hauptstraße',
  houseNumber: 12,
  postalCode: '80331',
  city: 'München',
  iban: 'DE02 1203 0000 0000 2020 51'
} as unknown as Owner

/**
 * The type default as the server stores it: one payment block.
 * @param config the block's stored config
 * @returns the template DTO
 */
function defaultTemplate(config: Record<string, unknown>): Template {
  const payment = {
    id: 'pay',
    type: 'payment',
    order: 0,
    data: { paymentMethod: 'Überweisung', bankName: '', iban: '{{iban}}', bic: '', reference: '{{verwendungszweck}}' },
    config
  }
  return { id: 5, name: 'Standard', documentTypeId: 1, isDefault: true, documentSpecific: false, blocks: JSON.stringify([payment]) } as unknown as Template
}

let requests: string[] = []
let routes: Record<string, () => unknown> = {}
const originalAdapter = apiClient.defaults.adapter

/** Answers a request from `routes` (by URL), or 404 like a server without that endpoint. */
const transport: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
  const url = String(config.url)
  requests.push(`${String(config.method).toUpperCase()} ${url}`)
  const route = routes[url]
  if (!route) {
    const response = { data: { code: 'notFound' }, status: 404, statusText: 'Not Found', headers: {}, config } as AxiosResponse
    throw new AxiosError('Not Found', AxiosError.ERR_BAD_REQUEST, config, null, response)
  }
  const data = route()
  if (data instanceof AxiosError) throw data
  return { data, status: 200, statusText: 'OK', headers: {}, config }
}

beforeEach(() => {
  requests = []
  routes = {
    '/templates/by-type/1': () => [],
    '/templates/default/1': () => defaultTemplate({ showBic: true, showGiroCode: true }),
    '/invoices/7/girocode': () => ({ image: JAVA_PNG, iban: 'DE02120300000000202051' })
  }
  apiClient.defaults.adapter = transport
})

afterEach(() => {
  apiClient.defaults.adapter = originalAdapter
})

/**
 * Opens "Anpassen…" for the invoice and renders the editor's page from what the section hands the
 * editor, exactly as `TemplateEditor` does.
 * @param previewMode the editor's choice between the document's data and sample data
 * @param edit a change the user makes in the editor before the page is rendered
 * @returns the HTML of the payment block and the editor's live data
 */
async function previewOfDocument(previewMode: 'live' | 'sample' = 'live', edit?: (form: TemplateForm) => void) {
  const wrapper = mount(DocumentLayoutSection, {
    props: { documentTypeId: 1, document: invoice, customer, modelValue: null },
    global: { stubs: { TemplateEditor: true } }
  })
  await flushPromises()
  await (wrapper.vm as unknown as { openCustomize: () => Promise<void> }).openCustomize()
  await flushPromises()
  const editor = wrapper.findComponent(TemplateEditor)
  expect(editor.exists(), 'the editor opens').toBe(true)
  const template = editor.props('template') as Template
  const liveData = editor.props('liveData') as LiveData | null
  const form = ref(formFromTemplate(template))
  edit?.(form.value)
  const { previewRows } = useTemplatePreview(form, ref(owner), () => liveData, ref(previewMode))
  const html = previewRows.value.flatMap(row => row.items.map(({ item }) => item.html)).join('')
  wrapper.unmount()
  return { html, liveData }
}

/** The `<img>` tags with the class `giro-code`. */
function giroImages(html: string): string[] {
  return (html.match(/<img\b[^>]*>/g) ?? []).filter(tag => /\bclass="[^"]*\bgiro-code\b[^"]*"/.test(tag))
}

describe('GiroCode in the editor preview of a document (#141)', () => {
  it('asks Java for the image of this document and shows it in the payment block', async () => {
    const { html } = await previewOfDocument()

    expect(requests).toContain('GET /invoices/7/girocode')
    const images = giroImages(html)
    expect(images, `in: ${html}`).toHaveLength(1)
    expect(images[0]).toContain(`src="${JAVA_PNG}"`)
    expect(html).toContain('DE02 1203 0000 0000 2020 51')
  })

  it('shows no code when Java answers that the document gets none (no IBAN, nothing open)', async () => {
    routes['/invoices/7/girocode'] = () => ({ image: null })

    const { html } = await previewOfDocument()

    expect(requests).toContain('GET /invoices/7/girocode')
    expect(giroImages(html)).toEqual([])
    expect(html).not.toContain('<img')
  })

  it('still opens the editor without a code when the image cannot be loaded', async () => {
    routes['/invoices/7/girocode'] = () =>
      new AxiosError('Service Unavailable', AxiosError.ERR_BAD_RESPONSE, undefined, null, {
        data: { code: 'unavailable' },
        status: 503,
        statusText: 'Service Unavailable',
        headers: {},
        config: {} as InternalAxiosRequestConfig
      })

    const { html } = await previewOfDocument()

    expect(requests).toContain('GET /invoices/7/girocode')
    expect(giroImages(html)).toEqual([])
  })

  it('a template with the option off shows no code, even with an image from Java', async () => {
    routes['/templates/default/1'] = () => defaultTemplate({ showBic: true })

    const { html, liveData } = await previewOfDocument()

    expect(requests).toContain('GET /invoices/7/girocode')
    expect(JSON.stringify(liveData)).toContain(JAVA_PNG)
    expect(giroImages(html)).toEqual([])
  })

  it('sample data has no payment data: no code in the sample preview', async () => {
    const { html } = await previewOfDocument('sample')

    expect(giroImages(html)).toEqual([])
    expect(html).not.toContain(JAVA_PNG)
  })
})

/**
 * Sets the IBAN field of the form's payment block, as typed in the block settings.
 * @param iban the new field value
 * @returns the edit for `previewOfDocument`
 */
function typeIban(iban: string) {
  return (form: TemplateForm) => {
    const payment = form.blocks.find(block => block.type === 'payment')
    expect(payment, 'the layout has a payment block').toBeDefined()
    if (payment) payment.data = { ...payment.data, iban }
  }
}

/** The preview HTML without whitespace, so an IBAN is found in any grouping. */
function compact(html: string): string {
  return html.replace(/\s+/g, '')
}

describe('the GiroCode only stands beside the account it encodes (#141)', () => {
  it('hides the code when the edited layout prints another IBAN', async () => {
    const { html } = await previewOfDocument('live', typeIban('DE89 3704 0044 0532 0130 00'))

    expect(compact(html), `in: ${html}`).toContain('DE89370400440532013000')
    expect(giroImages(html), 'no code of the old account beside the new one').toEqual([])
  })

  it('hides the code when Java encoded another account than the preview prints', async () => {
    routes['/invoices/7/girocode'] = () => ({ image: JAVA_PNG, iban: 'DE89370400440532013000' })

    const { html } = await previewOfDocument()

    expect(compact(html), `in: ${html}`).toContain('DE02120300000000202051')
    expect(giroImages(html), 'no foreign code beside the printed account').toEqual([])
  })

  it('keeps the code when the edited layout names the same account', async () => {
    const { html } = await previewOfDocument('live', typeIban('DE02120300000000202051'))

    const images = giroImages(html)
    expect(images, `in: ${html}`).toHaveLength(1)
    expect(images[0]).toContain(`src="${JAVA_PNG}"`)
  })
})

describe('the option "GiroCode" of the payment block (#141)', () => {
  it('is a toggle of the block settings, off by default', () => {
    const payment = getBlockByType('payment')
    expect(payment?.defaultConfig.showGiroCode).toBe(false)
    expect(payment?.settings.find(s => s.key === 'showGiroCode')?.kind).toBe('toggle')
    expect(createBlock('payment')?.config.showGiroCode).toBe(false)
  })

  it('stays off for a stored template that predates it', () => {
    const [block] = normalizeBlocks([{ id: 'p', type: 'payment', data: {}, config: { showBic: true } }])
    expect(block?.config.showGiroCode).toBe(false)
  })
})
