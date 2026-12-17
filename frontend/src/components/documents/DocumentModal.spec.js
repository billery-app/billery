import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import DocumentModal from './DocumentModal.vue'
import ConfirmHost from '../ui/ConfirmHost.vue'
import { session } from '../../services/platform/session.js'
import { formatDateTime } from '../../utils/format.ts'
import { DOCUMENT_DRAFT_DEBOUNCE_MS } from '../../composables/useDocumentDraft.ts'
import { documentDraftKey, readDocumentDraft, writeDocumentDraft } from '../../utils/documents/browserDocumentDraft.ts'

// The modal's watch on props.visible calls several services on open. The
// guards under test (onLayoutModeDefault, submit) only need a few of
// them; mock everything to keep the mount cheap and to avoid real
// network calls. Each test sets props.visible = false so the watch
// doesn't fire and the mocks stay unused.
vi.mock('../../services/api/invoiceService.js', () => ({
  default: {
    getInvoice: vi.fn(() => Promise.resolve({ data: {} })),
    getNextInvoiceNumber: vi.fn(() => Promise.resolve({ data: 'RE-2026-001' })),
    createInvoice: vi.fn(() => Promise.resolve({ data: { id: 99 } })),
    updateInvoice: vi.fn(() => Promise.resolve({ data: { id: 7 } })),
    reviseDocument: vi.fn(() => Promise.resolve({ data: { id: 8 } }))
  }
}))
vi.mock('../../services/api/templateService.js', () => ({
  default: {
    getTemplates: vi.fn(() => Promise.resolve({ data: [] })),
    getTemplatesByDocumentType: vi.fn(() => Promise.resolve({ data: [] })),
    getDefaultTemplate: vi.fn(() => Promise.resolve({ data: { id: 5, name: 'Default' } })),
    cloneForDocument: vi.fn(() => Promise.resolve({ data: { id: 99, name: 'clone' } })),
    getTemplate: vi.fn(() => Promise.resolve({ data: {} })),
    updateTemplate: vi.fn(() => Promise.resolve({ data: {} }))
  }
}))
vi.mock('../../services/api/customerService.js', () => ({
  default: {
    getCustomer: vi.fn(() => Promise.resolve({ data: {} }))
  }
}))
vi.mock('../../services/api/articleService.js', () => ({
  default: {
    getAll: vi.fn(() => Promise.resolve({ data: [] })),
    // the API answers with the stored entry, which is not in the `articles` prop yet
    createArticle: vi.fn(form => Promise.resolve({ data: { id: 31, ...form } })),
    createService: vi.fn(form => Promise.resolve({ data: { id: 32, ...form } }))
  }
}))
vi.mock('../../services/api/equipmentService.js', () => ({
  default: { getAll: vi.fn(() => Promise.resolve({ data: [] })) }
}))
vi.mock('../../services/api/ownerService.js', () => ({
  default: { getPrimaryOwner: vi.fn(() => Promise.resolve({ data: {} })) }
}))

const baseProps = () => ({
  visible: false,
  articles: [],
  services: [],
  invoice: null,
  documentType: 1
})

const invoiceWithOverride = {
  id: 7,
  customerId: 1,
  documentStatusId: 1,
  documentTypeId: 1,
  templateId: 42,
  items: [],
  invoiceNumber: 'RE-2026-001',
  paidDate: null
}

const invoiceWithoutOverride = {
  ...invoiceWithOverride,
  templateId: null
}

function mountModal(props) {
  return mount(DocumentModal, { props: { ...baseProps(), ...props } })
}

describe('Local document dates', () => {
  afterEach(() => vi.useRealTimers())

  it.each([
    [1, '2027-01-01T00:30:00'], [2, '2027-07-01T01:30:00'], [3, '2027-01-01T00:30:00']
  ])('uses the local date when opening document type %i', async (documentType, time) => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(time))
    const wrapper = mountModal({ documentType })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(wrapper.get('input[type="date"]').element.value).toBe(time.slice(0, 10))
    wrapper.unmount()
  })
})

describe('DocumentModal — narrow-screen structure', () => {
  it('keeps save and cancel actions fixed outside the scrolling form fields', () => {
    const wrapper = mountModal({ visible: true })
    const form = wrapper.find('.modal-form')

    expect(wrapper.find('.document-modal').exists()).toBe(true)
    expect(form.find('.scroll-container').exists()).toBe(true)
    expect(form.find('.form-actions').exists()).toBe(true)
    expect(form.find('.scroll-container .form-actions').exists()).toBe(false)
  })

  it('restores the captured page zoom when document text fields lose focus', async () => {
    const viewportDescriptor = Object.getOwnPropertyDescriptor(window, 'visualViewport')
    const viewport = { scale: 1 }
    Object.defineProperty(window, 'visualViewport', { configurable: true, value: viewport })
    let viewportMeta = document.querySelector('meta[name="viewport"]')
    const hadViewportMeta = !!viewportMeta
    if (!viewportMeta) {
      viewportMeta = document.createElement('meta')
      viewportMeta.name = 'viewport'
      viewportMeta.content = 'width=device-width, initial-scale=1.0'
      document.head.appendChild(viewportMeta)
    }
    const originalContent = viewportMeta.content
    const wrapper = mount(DocumentModal, {
      props: { ...baseProps() },
      attachTo: document.body
    })

    try {
      await wrapper.setProps({ visible: true })
      await flushPromises()
      vi.useFakeTimers() // the zoom reset waits on timers: advance them instead of sleeping
      const fields = [
        wrapper.find('.document-notes-input').element,
        wrapper.find('.invoice-number-preview').element
      ]

      for (const field of fields) {
        viewport.scale = 1
        field.focus()
        expect(document.activeElement).toBe(field)

        viewport.scale = 1.25
        field.blur()
        expect(document.activeElement).not.toBe(field)
        expect(viewportMeta.content).toContain('maximum-scale=1')

        viewport.scale = 1
        await vi.advanceTimersByTimeAsync(150)
        expect(viewportMeta.content).toContain('maximum-scale=1')
        await vi.advanceTimersByTimeAsync(500)
        expect(viewportMeta.content).toBe(originalContent)
      }
    } finally {
      vi.useRealTimers()
      wrapper.unmount()
      wrapper.element.remove()
      if (hadViewportMeta) viewportMeta.content = originalContent
      else viewportMeta.remove()
      if (viewportDescriptor) Object.defineProperty(window, 'visualViewport', viewportDescriptor)
      else delete window.visualViewport
    }
  })

  it('restores the page zoom when the keyboard closes even while a field stays focused', async () => {
    const viewportDescriptor = Object.getOwnPropertyDescriptor(window, 'visualViewport')
    const viewport = new EventTarget()
    viewport.scale = 1
    viewport.height = 800
    Object.defineProperty(window, 'visualViewport', { configurable: true, value: viewport })
    let viewportMeta = document.querySelector('meta[name="viewport"]')
    const hadViewportMeta = !!viewportMeta
    if (!viewportMeta) {
      viewportMeta = document.createElement('meta')
      viewportMeta.name = 'viewport'
      viewportMeta.content = 'width=device-width, initial-scale=1.0'
      document.head.appendChild(viewportMeta)
    }
    const originalContent = viewportMeta.content
    const wrapper = mount(DocumentModal, {
      props: { ...baseProps() },
      attachTo: document.body
    })

    try {
      await wrapper.setProps({ visible: true })
      await flushPromises()
      vi.useFakeTimers() // the zoom reset waits on timers: advance them instead of sleeping
      const notes = wrapper.find('.document-notes-input').element
      notes.focus()

      // Opening the keyboard shortens the visual viewport and the browser
      // magnifies the page. Closing it expands the viewport at the new scale.
      viewport.height = 500
      viewport.scale = 1.25
      viewport.dispatchEvent(new Event('resize'))
      viewport.height = 640
      viewport.dispatchEvent(new Event('resize'))

      expect(document.activeElement).toBe(notes)
      await vi.advanceTimersByTimeAsync(190)
      expect(viewportMeta.content).toContain('maximum-scale=1')

      viewport.scale = 1
      await vi.advanceTimersByTimeAsync(150)
      expect(viewportMeta.content).toContain('maximum-scale=1')
      await vi.advanceTimersByTimeAsync(500)
      expect(viewportMeta.content).toBe(originalContent)
    } finally {
      vi.useRealTimers()
      wrapper.unmount()
      wrapper.element.remove()
      if (hadViewportMeta) viewportMeta.content = originalContent
      else viewportMeta.remove()
      if (viewportDescriptor) Object.defineProperty(window, 'visualViewport', viewportDescriptor)
      else delete window.visualViewport
    }
  })

  it('uses the native virtual-keyboard close event when the viewport does not expand', async () => {
    const viewportDescriptor = Object.getOwnPropertyDescriptor(window, 'visualViewport')
    const keyboardDescriptor = Object.getOwnPropertyDescriptor(navigator, 'virtualKeyboard')
    const viewport = new EventTarget()
    viewport.scale = 1
    viewport.height = 800
    const virtualKeyboard = new EventTarget()
    virtualKeyboard.boundingRect = { height: 0 }
    Object.defineProperty(window, 'visualViewport', { configurable: true, value: viewport })
    Object.defineProperty(navigator, 'virtualKeyboard', { configurable: true, value: virtualKeyboard })
    let viewportMeta = document.querySelector('meta[name="viewport"]')
    const hadViewportMeta = !!viewportMeta
    if (!viewportMeta) {
      viewportMeta = document.createElement('meta')
      viewportMeta.name = 'viewport'
      viewportMeta.content = 'width=device-width, initial-scale=1.0'
      document.head.appendChild(viewportMeta)
    }
    const originalContent = viewportMeta.content
    const wrapper = mount(DocumentModal, {
      props: { ...baseProps() },
      attachTo: document.body
    })

    try {
      await wrapper.setProps({ visible: true })
      await flushPromises()
      vi.useFakeTimers() // the zoom reset waits on timers: advance them instead of sleeping
      const notes = wrapper.find('.document-notes-input').element
      notes.focus()

      virtualKeyboard.boundingRect = { height: 300 }
      virtualKeyboard.dispatchEvent(new Event('geometrychange'))
      viewport.scale = 1.25
      virtualKeyboard.boundingRect = { height: 0 }
      virtualKeyboard.dispatchEvent(new Event('geometrychange'))

      expect(document.activeElement).toBe(notes)
      await vi.advanceTimersByTimeAsync(190)
      expect(viewportMeta.content).toContain('maximum-scale=1')

      viewport.scale = 1
      await vi.advanceTimersByTimeAsync(150)
      expect(viewportMeta.content).toContain('maximum-scale=1')
      await vi.advanceTimersByTimeAsync(500)
      expect(viewportMeta.content).toBe(originalContent)
    } finally {
      vi.useRealTimers()
      wrapper.unmount()
      wrapper.element.remove()
      if (hadViewportMeta) viewportMeta.content = originalContent
      else viewportMeta.remove()
      if (viewportDescriptor) Object.defineProperty(window, 'visualViewport', viewportDescriptor)
      else delete window.visualViewport
      if (keyboardDescriptor) Object.defineProperty(navigator, 'virtualKeyboard', keyboardDescriptor)
      else delete navigator.virtualKeyboard
    }
  })

})

describe('DocumentModal — customer selection', () => {
  it('takes the customer chosen in the picker into the form', async () => {
    const { default: CustomerPicker } = await import('../masterdata/CustomerPicker.vue')
    const wrapper = mountModal({ visible: true })

    wrapper.findComponent(CustomerPicker).vm.$emit('update:modelValue', 7)
    wrapper.findComponent(CustomerPicker).vm.$emit('update:customer', { id: 7, firstName: 'Max', lastName: 'Zimmer' })
    await wrapper.vm.$nextTick()

    expect(wrapper.vm.form.customerId).toBe(7)
    expect(wrapper.findComponent(CustomerPicker).props('modelValue')).toBe(7)
    wrapper.unmount()
  })
})

describe('DocumentModal — Layout override clear-confirmations', () => {
  let confirmSpy
  beforeEach(() => {
    // Reset all vi.fn() call histories between tests so that
    // not.toHaveBeenCalled() assertions in later tests are not
    // polluted by calls from earlier tests (the shared
    // `vi.mock('../../services/...')` instances persist across the
    // whole file otherwise).
    vi.clearAllMocks()
    confirmSpy = vi.spyOn(window, 'confirm')
  })
  afterEach(() => {
    confirmSpy.mockRestore()
  })

  describe('Guard D: submit() safety net for silent templateId loss', () => {
    it('asks for confirmation when form has no override but server has one', async () => {
      const wrapper = mountModal({ invoice: invoiceWithOverride })
      wrapper.vm.form.customerId = 1
      wrapper.vm.form.templateId = null
      confirmSpy.mockReturnValue(false)
      await wrapper.vm.submit()
      expect(confirmSpy).toHaveBeenCalled()
      const lastCall = confirmSpy.mock.calls[confirmSpy.mock.calls.length - 1]
      expect(lastCall[0]).toMatch(/individuelle Vorlage/)
    })

    it('cancelled: does not call the save API', async () => {
      const wrapper = mountModal({ invoice: invoiceWithOverride })
      wrapper.vm.form.customerId = 1
      wrapper.vm.form.templateId = null
      confirmSpy.mockReturnValue(false)
      const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
      await wrapper.vm.submit()
      expect(invoiceAPI.updateInvoice).not.toHaveBeenCalled()
    })

    it('confirmed: proceeds to the save API', async () => {
      const wrapper = mountModal({ invoice: invoiceWithOverride })
      wrapper.vm.form.customerId = 1
      wrapper.vm.form.templateId = null
      confirmSpy.mockReturnValue(true)
      const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
      await wrapper.vm.submit()
      expect(invoiceAPI.updateInvoice).toHaveBeenCalled()
    })

    it('no confirmation for new documents (props.invoice null)', async () => {
      const wrapper = mountModal({ invoice: null })
      wrapper.vm.form.customerId = 1
      wrapper.vm.form.templateId = null
      confirmSpy.mockReturnValue(false)
      await wrapper.vm.submit()
      // Guard D doesn't fire for new documents; no extra confirm beyond
      // the existing customerId check (which uses alert, not confirm).
      const guardDCalls = confirmSpy.mock.calls.filter(
        (c) => /individuelle Vorlage/.test(c[0])
      )
      expect(guardDCalls).toHaveLength(0)
    })

    it('no confirmation when form already mirrors server (templateId is set)', async () => {
      const wrapper = mountModal({ invoice: invoiceWithOverride })
      wrapper.vm.form.customerId = 1
      // form.templateId is null initially, simulate the user keeping the override
      wrapper.vm.form.templateId = 42
      confirmSpy.mockReturnValue(false)
      await wrapper.vm.submit()
      const guardDCalls = confirmSpy.mock.calls.filter(
        (c) => /individuelle Vorlage/.test(c[0])
      )
      expect(guardDCalls).toHaveLength(0)
    })
  })
})

describe('DocumentModal — VAT per line and tax treatment', () => {
  const draftWithTwoRates = {
    id: 7,
    customerId: 1,
    documentStatusId: 1,
    documentTypeId: 1,
    templateId: null,
    invoiceNumber: 'ENTWURF',
    taxTreatment: 'STANDARD',
    items: [
      { itemType: 'ARTICLE', itemId: 1, itemName: 'Beratung', quantity: 1, unitPrice: 100, unit: 'Std', taxRate: 19, children: [] },
      { itemType: 'ARTICLE', itemId: 2, itemName: 'Buch', quantity: 2, unitPrice: 25, unit: 'Stk', taxRate: 7, children: [] }
    ]
  }

  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows net, VAT per rate and gross, and sends rates and treatment', async () => {
    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    const wrapper = mountModal({ invoice: draftWithTwoRates })
    await wrapper.setProps({ visible: true })
    await flushPromises()

    // Intl puts a non-breaking space before "€"; compare with plain spaces.
    const totals = wrapper.find('[data-testid="totals-summary"]').text().replace(/\s/g, ' ')
    expect(totals).toContain('MwSt. 7 % auf 50,00 €')
    expect(totals).toContain('3,50 €')
    expect(totals).toContain('MwSt. 19 % auf 100,00 €')
    expect(totals).toContain('172,50 €')
    expect(wrapper.findAll('[data-testid="item-tax-rate"]')).toHaveLength(2)

    await wrapper.vm.submit()

    const sent = invoiceAPI.updateInvoice.mock.calls[0][1]
    expect(sent.taxTreatment).toBe('STANDARD')
    expect(sent.items.map(i => i.taxRate)).toEqual([19, 7])
    expect(sent.items[0].unit).toBe('Std')
  })

  it('locks a Kleinunternehmer to § 19 UStG without rate selection', async () => {
    const { default: ownerAPI } = await import('../../services/api/ownerService.js')
    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    ownerAPI.getPrimaryOwner.mockResolvedValueOnce({ data: { smallBusiness: true } })
    const wrapper = mountModal({ invoice: draftWithTwoRates })
    await wrapper.setProps({ visible: true })
    await flushPromises()

    expect(wrapper.find('[data-testid="small-business-info"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="tax-treatment"]').exists()).toBe(false)
    expect(wrapper.findAll('[data-testid="item-tax-rate"]')).toHaveLength(0)
    expect(wrapper.find('[data-testid="totals-summary"]').text()).toContain('§ 19 UStG')

    await wrapper.vm.submit()
    expect(invoiceAPI.updateInvoice.mock.calls[0][1].taxTreatment).toBe('SMALL_BUSINESS')
  })
})

describe('DocumentModal — title', () => {
  it.each([
    [1, 'Neue Rechnung'],
    [2, 'Neues Angebot'],
    [3, 'Neuer Kostenvoranschlag'],
    [4, 'Neue Teilrechnung']
  ])('type %i is titled "%s" when created', (documentType, title) => {
    const wrapper = mountModal({ visible: true, documentType })
    expect(wrapper.find('h2').text()).toBe(title)
  })

  it('reads "Rechnung bearbeiten" when an invoice is edited', () => {
    const wrapper = mountModal({ visible: true, invoice: invoiceWithoutOverride })
    expect(wrapper.find('h2').text()).toBe('Rechnung bearbeiten')
  })
})

describe('DocumentModal — linked article/service suggestions (#79)', () => {
  const linkedArticles = [
    { id: 1, name: 'Heizkörper Typ 22', description: '600x1000', salesPrice: 180, unit: 'Stk', taxRate: 19 },
    { id: 2, name: 'Thermostatventil', description: 'Standard', salesPrice: 25, unit: 'Stk', taxRate: 19 }
  ]
  const linkedServices = [
    { id: 10, name: 'Allgemeine Wartung', description: 'Inspektion', hourlyRate: 70, unit: 'Std', taxRate: 19, articleId: null },
    { id: 11, name: 'Heizkörper-Montage', description: 'Inkl. Entlüften', hourlyRate: 85, unit: 'Std', taxRate: 19, articleId: 1 }
  ]

  async function openWithCatalog() {
    const wrapper = mountModal({ articles: linkedArticles, services: linkedServices, documentType: 2 })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    return wrapper
  }

  it('suggests the linked service under an added article and puts it first in the service dropdown', async () => {
    const wrapper = await openWithCatalog()

    await wrapper.find('[data-testid="article-select"]').setValue(1)
    await wrapper.find('[data-testid="add-selected-article"]').trigger('click')

    // Quiet inline suggestion right below the article line
    const suggestionBar = wrapper.find('[data-testid="item-suggestions"]')
    expect(suggestionBar.exists()).toBe(true)
    expect(suggestionBar.text()).toContain('Heizkörper-Montage')

    // Linked service also floats to the first optgroup of the service selector
    const serviceTab = wrapper.findAll('.item-type-tabs .tab').find(b => b.text() === 'Leistungen')
    await serviceTab.trigger('click')
    const groups = wrapper.findAll('[data-testid="service-select"] optgroup')
    expect(groups).toHaveLength(2)
    expect(groups[0].find('option').text()).toContain('Heizkörper-Montage')

    // One click adds the service as a line right below and removes the suggestion
    await wrapper.find('[data-testid="suggestion-add"]').trigger('click')
    expect(wrapper.vm.form.items).toHaveLength(2)
    expect(wrapper.vm.form.items[1]).toMatchObject({ itemType: 'service', itemId: 11, itemName: 'Heizkörper-Montage' })
    expect(wrapper.find('[data-testid="item-suggestions"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('adds a suggested service as a sub-item on click', async () => {
    const wrapper = await openWithCatalog()

    await wrapper.find('[data-testid="article-select"]').setValue(1)
    await wrapper.find('[data-testid="add-selected-article"]').trigger('click')
    await wrapper.find('[data-testid="suggestion-add-sub"]').trigger('click')

    expect(wrapper.vm.form.items).toHaveLength(1)
    expect(wrapper.vm.form.items[0].children).toHaveLength(1)
    expect(wrapper.vm.form.items[0].children[0]).toMatchObject({ itemType: 'service', itemId: 11 })
    expect(wrapper.find('[data-testid="item-suggestions"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('suggests the linked article when a service is added and allows dismissing it', async () => {
    const wrapper = await openWithCatalog()

    const serviceTab = wrapper.findAll('.item-type-tabs .tab').find(b => b.text() === 'Leistungen')
    await serviceTab.trigger('click')
    await wrapper.find('[data-testid="service-select"]').setValue(11)
    await wrapper.find('[data-testid="add-selected-service"]').trigger('click')

    expect(wrapper.find('[data-testid="item-suggestions"]').text()).toContain('Heizkörper Typ 22')
    await wrapper.find('[data-testid="suggestion-dismiss"]').trigger('click')
    expect(wrapper.find('[data-testid="item-suggestions"]').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('DocumentModal — a new article or service from the form', () => {
  it.each([
    ['Neuen Artikel anlegen', 'article', { name: 'Ventil', salesPrice: 12 }, { unitPrice: 12 }],
    ['Neue Leistung anlegen', 'service', { name: 'Notdienst', hourlyRate: 95 }, { unitPrice: 95 }]
  ])('"%s" opens the catalog dialog and the new %s lands in the document', async (title, type, fields, expected) => {
    const wrapper = mountModal({ documentType: 2 })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    if (type === 'service') {
      await wrapper.findAll('.item-type-tabs .tab').find(b => b.text() === 'Leistungen').trigger('click')
    }

    await wrapper.find(`button[title="${title}"]`).trigger('click')
    const dialog = wrapper.findComponent({ name: 'ArticleServiceCreateModal' })
    expect(dialog.props('itemType')).toBe(type)
    const inputs = dialog.findAll('input')
    await inputs[0].setValue(fields.name)
    // the catalog dialog asks for the tax rate, which the old inline form left out
    await dialog.find('select').setValue(7)
    const price = dialog.findAll('input[type="number"]').at(type === 'article' ? 1 : 0)
    await price.setValue(type === 'article' ? fields.salesPrice : fields.hourlyRate)
    await dialog.find('form').trigger('submit')
    await flushPromises()

    expect(wrapper.emitted(`reload-${type}s`)).toHaveLength(1)
    expect(wrapper.vm.form.items).toHaveLength(1)
    expect(wrapper.vm.form.items[0]).toMatchObject({
      itemType: type,
      itemId: type === 'article' ? 31 : 32,
      itemName: fields.name,
      taxRate: 7,
      ...expected
    })
    expect(wrapper.findComponent({ name: 'ArticleServiceCreateModal' }).find('form').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('DocumentModal — the deadline by document type (Prüfbericht F5)', () => {
  const offer = { ...invoiceWithoutOverride, id: 8, documentTypeId: 2, documentStatusId: 1, invoiceNumber: 'AN-2026-008', dueDate: '2026-12-15', offerValidUntil: '2026-12-31' }

  it('edits an offer\'s validity under "Gültig bis" and sends it', async () => {
    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    const wrapper = mountModal({ invoice: offer })
    await wrapper.setProps({ visible: true })
    await flushPromises()

    const field = wrapper.get('[data-testid="document-deadline"]')
    expect(field.element.closest('.form-group').textContent).toContain('Gültig bis')
    expect(field.element.value).toBe('2026-12-31')
    await field.setValue('2027-01-15')
    await wrapper.vm.submit()

    expect(invoiceAPI.updateInvoice.mock.calls.at(-1)[1]).toMatchObject({ offerValidUntil: '2027-01-15' })
  })

  it('shows no deadline for a cost calculation and "Fälligkeitsdatum" for an invoice', async () => {
    const calculation = mountModal({ invoice: { ...offer, documentTypeId: 3, offerValidUntil: null } })
    await calculation.setProps({ visible: true })
    await flushPromises()
    expect(calculation.find('[data-testid="document-deadline"]').exists()).toBe(false)

    const invoice = mountModal({ invoice: { ...invoiceWithoutOverride, dueDate: '2026-11-01' } })
    await invoice.setProps({ visible: true })
    await flushPromises()
    const field = invoice.get('[data-testid="document-deadline"]')
    expect(field.element.closest('.form-group').textContent).toContain('Fälligkeitsdatum')
    expect(field.element.value).toBe('2026-11-01')
  })
})

describe('DocumentModal — editing a sent offer', () => {
  const sentOffer = {
    ...invoiceWithoutOverride, id: 21, documentTypeId: 2, documentStatusId: 2, invoiceNumber: 'AN-2026-021',
    items: [{ id: 1, itemType: 'service', itemId: 0, itemName: 'Beratung', quantity: 1, unitPrice: 100, taxRate: 19 }]
  }

  it('makes the next version in one server step, never cancel and create as two requests', async () => {
    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    vi.mocked(invoiceAPI.updateInvoice).mockClear()
    vi.mocked(invoiceAPI.createInvoice).mockClear()
    const wrapper = mountModal({ invoice: sentOffer })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    wrapper.vm.form.items.push({ ...wrapper.vm.form.items[0], _key: 'second', id: null })

    await wrapper.vm.submit()

    expect(invoiceAPI.reviseDocument).toHaveBeenCalledTimes(1)
    expect(vi.mocked(invoiceAPI.reviseDocument).mock.calls[0][0]).toBe(21)
    expect(invoiceAPI.updateInvoice).not.toHaveBeenCalled()
    expect(invoiceAPI.createInvoice).not.toHaveBeenCalled()
  })

  it('makes a new version when only a line price changes', async () => {
    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    vi.mocked(invoiceAPI.reviseDocument).mockClear()
    vi.mocked(invoiceAPI.updateInvoice).mockClear()
    const wrapper = mountModal({ invoice: sentOffer })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    wrapper.vm.form.items[0].unitPrice = 125

    await wrapper.vm.submit()

    expect(invoiceAPI.reviseDocument).toHaveBeenCalledTimes(1)
    expect(invoiceAPI.reviseDocument.mock.calls[0][1].items[0].unitPrice).toBe(125)
    expect(invoiceAPI.updateInvoice).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('does not call PUT or create a revision when the offer content is unchanged', async () => {
    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    vi.mocked(invoiceAPI.reviseDocument).mockClear()
    vi.mocked(invoiceAPI.updateInvoice).mockClear()
    const wrapper = mountModal({ invoice: sentOffer })
    await wrapper.setProps({ visible: true })
    await flushPromises()

    await wrapper.vm.submit()

    expect(invoiceAPI.updateInvoice).not.toHaveBeenCalled()
    expect(invoiceAPI.reviseDocument).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})

describe('DocumentModal — browser-local draft recovery', () => {
  const scope = { mode: 'selfhost', documentId: null, documentTypeId: 2 }
  const key = documentDraftKey(scope)
  const savedAt = new Date('2026-12-17T10:15:00.000Z')
  const savedForm = {
    customerId: 17,
    invoiceDate: '2026-12-16',
    dueDate: '2027-01-16',
    workStartDate: '2026-12-17',
    workEndDate: '',
    notes: 'Vor dem Schließen notiert',
    items: [{
      itemType: 'service', itemId: 3, itemName: 'Beratung', itemDescription: '',
      quantity: 2, unitPrice: 100, unit: 'Std', taxRate: 19, children: []
    }],
    templateId: 12,
    taxTreatment: 'STANDARD',
    taxExemptionReason: '',
    showWorkEndDate: false
  }

  beforeEach(() => {
    vi.clearAllMocks()
    vi.useRealTimers()
    window.localStorage.clear()
    session.mode = 'selfhost'
    session.user = null
    session.activeTenantId = null
  })

  afterEach(() => {
    vi.useRealTimers()
    window.localStorage.clear()
  })

  it('debounces a new form draft and removes it after a successful save', async () => {
    const wrapper = mountModal({ documentType: 2 })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    vi.useFakeTimers()
    wrapper.vm.form.customerId = 17
    wrapper.vm.form.notes = 'Noch offen'
    await wrapper.vm.$nextTick()

    expect(readDocumentDraft(key)).toBeNull()
    await vi.advanceTimersByTimeAsync(DOCUMENT_DRAFT_DEBOUNCE_MS - 1)
    expect(readDocumentDraft(key)).toBeNull()
    await vi.advanceTimersByTimeAsync(1)
    expect(readDocumentDraft(key).data.notes).toBe('Noch offen')

    const { default: invoiceAPI } = await import('../../services/api/invoiceService.js')
    await wrapper.vm.submit()
    expect(invoiceAPI.createInvoice).toHaveBeenCalledTimes(1)
    expect(readDocumentDraft(key)).toBeNull()
    wrapper.unmount()
  })

  it('flushes a pending draft when the editor closes before the debounce settles', async () => {
    const wrapper = mountModal({ documentType: 2 })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    vi.useFakeTimers()
    wrapper.vm.form.notes = 'Direkt vor dem Schließen'
    await wrapper.vm.$nextTick()

    await wrapper.setProps({ visible: false })
    await flushPromises()

    expect(readDocumentDraft(key)?.data.notes).toBe('Direkt vor dem Schließen')
    wrapper.unmount()
  })

  it('offers recovery with its saved time and applies the selected draft', async () => {
    writeDocumentDraft(key, savedForm, savedAt)
    const host = mount(ConfirmHost, { attachTo: document.body })
    const wrapper = mountModal({ documentType: 2 })
    await wrapper.setProps({ visible: true })
    await flushPromises()

    const dialog = host.find('[data-testid="confirm-dialog"]')
    expect(dialog.text()).toContain(formatDateTime(savedAt.toISOString()))
    expect(host.find('[data-testid="confirm-ok"]').text()).toBe('Wiederherstellen')
    await host.find('[data-testid="confirm-ok"]').trigger('click')
    await flushPromises()

    expect(wrapper.vm.form.customerId).toBe(17)
    expect(wrapper.vm.form.notes).toBe('Vor dem Schließen notiert')
    expect(wrapper.vm.form.items[0].unitPrice).toBe(100)
    expect(readDocumentDraft(key)).not.toBeNull()
    wrapper.unmount()
    host.unmount()
  })

  it('deletes a stored draft only when the user explicitly chooses discard', async () => {
    writeDocumentDraft(key, savedForm, savedAt)
    const host = mount(ConfirmHost, { attachTo: document.body })
    const wrapper = mountModal({ documentType: 2 })
    await wrapper.setProps({ visible: true })
    await flushPromises()

    expect(host.find('[data-testid="confirm-cancel"]').text()).toBe('Verwerfen')
    await host.find('[data-testid="confirm-cancel"]').trigger('click')
    await flushPromises()

    expect(wrapper.vm.form.notes).toBe('')
    expect(readDocumentDraft(key)).toBeNull()
    wrapper.unmount()
    host.unmount()
  })

  it('keeps the stored draft when the recovery prompt is dismissed', async () => {
    writeDocumentDraft(key, savedForm, savedAt)
    const host = mount(ConfirmHost, { attachTo: document.body })
    const wrapper = mountModal({ documentType: 2 })
    await wrapper.setProps({ visible: true })
    await flushPromises()

    await host.find('[data-testid="confirm-dialog"]').trigger('keydown', { key: 'Escape' })
    await flushPromises()

    expect(wrapper.vm.form.notes).toBe('')
    expect(readDocumentDraft(key)).not.toBeNull()
    wrapper.unmount()
    host.unmount()
  })
})
