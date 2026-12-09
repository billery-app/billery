import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DocumentLayoutSection from './DocumentLayoutSection.vue'
import templateAPI from '../../services/api/templateService.js'
import type { components } from '../../api/schema'

vi.mock('../../services/api/templateService.js', () => ({
  default: {
    getTemplatesByDocumentType: vi.fn(() => Promise.resolve({ data: [{ id: 3, name: 'Schlicht', isDefault: false }] })),
    getDefaultTemplate: vi.fn(() => Promise.resolve({ data: { id: 5, name: 'Default' } })),
    getTemplate: vi.fn(() => Promise.resolve({ data: { id: 42, name: 'Eigene', documentSpecific: true } })),
    cloneForDocument: vi.fn(() => Promise.resolve({ data: { id: 99, name: 'clone' } })),
    updateTemplate: vi.fn(() => Promise.resolve({ data: {} }))
  }
}))
vi.mock('../../services/api/customerService.js', () => ({
  default: { getCustomer: vi.fn(() => Promise.resolve({ data: { id: 1, name: 'Kunde' } })) }
}))

type Invoice = components['schemas']['InvoiceDto']
type Template = components['schemas']['InvoiceTemplateDto']

const withOwnCopy = { id: 7, customerId: 1, documentTypeId: 1, templateId: 42, items: [] } as unknown as Invoice
const withoutOwnCopy = { ...withOwnCopy, templateId: null } as unknown as Invoice
/** What the template editor emits on save: its form, without an id of its own. */
const editorForm = { name: 'Mein Layout', blocks: '[{"id":"h","type":"header"}]' } as unknown as Template

/** The section as the document form uses it, with `v-model` wired up. */
function mountSection(document: Invoice | null, templateId: number | null) {
  const wrapper = mount(DocumentLayoutSection, {
    props: {
      documentTypeId: 1,
      document,
      modelValue: templateId,
      'onUpdate:modelValue': (value: number | null) => wrapper.setProps({ modelValue: value })
    },
    global: { stubs: { TemplateEditor: true } }
  })
  return wrapper
}

const chosen = (wrapper: ReturnType<typeof mountSection>) => wrapper.props('modelValue')
const editorOpen = (wrapper: ReturnType<typeof mountSection>) =>
  wrapper.find('.template-editor-modal').exists()

describe('DocumentLayoutSection', () => {
  let confirmSpy: ReturnType<typeof vi.spyOn>

  beforeEach(() => {
    vi.clearAllMocks()
    confirmSpy = vi.spyOn(window, 'confirm')
  })
  afterEach(() => {
    confirmSpy.mockRestore()
  })

  it('offers the saved templates of the type and preselects the first one', async () => {
    const wrapper = mountSection(withoutOwnCopy, null)
    await flushPromises()
    expect(templateAPI.getTemplatesByDocumentType).toHaveBeenCalledWith(1)
    expect(wrapper.findAll('option').map(o => o.text())).toContain('Schlicht')

    await wrapper.find('input[value="pick"]').trigger('change')
    expect(chosen(wrapper)).toBe(3)
  })

  it('a new document cannot get an own copy yet', () => {
    const wrapper = mountSection(null, null)
    expect(wrapper.find('.layout-row > button').attributes('disabled')).toBeDefined()
  })

  describe('"Standardvorlage" asks before dropping an own copy', () => {
    it.each([
      [false, 42],
      [true, null]
    ])('answered %s: the template is %s', async (answer, expected) => {
      const wrapper = mountSection(withOwnCopy, 42)
      confirmSpy.mockReturnValue(answer)
      await wrapper.find('input[value="default"]').trigger('change')
      await flushPromises()
      expect(confirmSpy).toHaveBeenCalledTimes(1)
      expect(String(confirmSpy.mock.calls[0]?.[0])).toMatch(/individuelle Vorlage/i)
      expect(chosen(wrapper)).toBe(expected)
    })

    it.each([
      ['without an own copy', withoutOwnCopy],
      ['for a new document', null]
    ])('does not ask %s', async (_case, document) => {
      const wrapper = mountSection(document, 3)
      await wrapper.find('input[value="default"]').trigger('change')
      await flushPromises()
      expect(confirmSpy).not.toHaveBeenCalled()
      expect(chosen(wrapper)).toBeNull()
    })
  })

  describe('"Anpassen…" creates the own copy only when the editor saves', () => {
    it('opens the type default as a draft and creates nothing', async () => {
      const wrapper = mountSection(withoutOwnCopy, null)
      await wrapper.vm.openCustomize()
      expect(templateAPI.getDefaultTemplate).toHaveBeenCalledWith(1)
      expect(templateAPI.cloneForDocument).not.toHaveBeenCalled()
      expect(editorOpen(wrapper)).toBe(true)
      expect(chosen(wrapper)).toBeNull()
    })

    it('cancelling the editor leaves the document without a copy', async () => {
      const wrapper = mountSection(withoutOwnCopy, null)
      await wrapper.vm.openCustomize()
      wrapper.vm.closeTemplateEditor()
      await flushPromises()
      expect(templateAPI.cloneForDocument).not.toHaveBeenCalled()
      expect(templateAPI.updateTemplate).not.toHaveBeenCalled()
      expect(editorOpen(wrapper)).toBe(false)
      expect(chosen(wrapper)).toBeNull()
    })

    it('saving creates the copy from the draft in one call and chooses it', async () => {
      vi.mocked(templateAPI.cloneForDocument).mockResolvedValueOnce({ data: { id: 314 } } as never)
      const wrapper = mountSection(withoutOwnCopy, null)
      await wrapper.vm.openCustomize()
      await wrapper.vm.onCustomTemplateSaved(editorForm)
      expect(templateAPI.cloneForDocument).toHaveBeenCalledWith(7, 5, editorForm)
      expect(chosen(wrapper)).toBe(314)
      expect(editorOpen(wrapper)).toBe(false)
    })
    it('a shared template chosen in the picker is copied, never changed (#110)', async () => {
      vi.mocked(templateAPI.getTemplate).mockResolvedValueOnce({
        data: { id: 3, name: 'Schlicht', documentSpecific: false }
      } as never)
      vi.mocked(templateAPI.cloneForDocument).mockResolvedValueOnce({ data: { id: 315 } } as never)
      const wrapper = mountSection(withoutOwnCopy, 3)
      await wrapper.vm.openCustomize()
      expect(templateAPI.getTemplate).toHaveBeenCalledWith(3)
      await wrapper.vm.onCustomTemplateSaved(editorForm)
      expect(templateAPI.updateTemplate).not.toHaveBeenCalled()
      expect(templateAPI.cloneForDocument).toHaveBeenCalledWith(7, 3, editorForm)
      expect(chosen(wrapper)).toBe(315)
    })
  })

  describe('an existing own copy is edited in place (2026-06-20 bug)', () => {
    it('reopens the copy instead of making another one', async () => {
      const wrapper = mountSection(withOwnCopy, 42)
      await wrapper.vm.openCustomize()
      expect(templateAPI.getTemplate).toHaveBeenCalledWith(42)
      expect(templateAPI.cloneForDocument).not.toHaveBeenCalled()
      expect(editorOpen(wrapper)).toBe(true)
    })

    it('saving writes the editor form into the copy', async () => {
      const wrapper = mountSection(withOwnCopy, 42)
      await wrapper.vm.openCustomize()
      await wrapper.vm.onCustomTemplateSaved(editorForm)
      expect(templateAPI.updateTemplate).toHaveBeenCalledWith(42, editorForm)
      expect(templateAPI.cloneForDocument).not.toHaveBeenCalled()
      expect(chosen(wrapper)).toBe(42)
    })

    it('without a template to write into, saving does nothing', async () => {
      const wrapper = mountSection(withOwnCopy, null)
      await wrapper.vm.onCustomTemplateSaved(editorForm)
      expect(templateAPI.updateTemplate).not.toHaveBeenCalled()
      expect(templateAPI.cloneForDocument).not.toHaveBeenCalled()
    })
  })
})
