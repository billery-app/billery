import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'

vi.mock('../../services/api/ownerService.js', () => ({
  default: {
    createOwner: vi.fn(() => Promise.resolve({ data: {} })),
    updateOwner: vi.fn((id, owner) => Promise.resolve({ data: owner }))
  }
}))

import ownerAPI from '../../services/api/ownerService.js'
import OwnerModal from './OwnerModal.vue'

/** The owner as GET /api/owners returns it: the flag is called smallBusiness. */
const fromApi = { id: 3, firstName: 'Max', lastName: 'Muster', companyName: 'Muster GmbH', houseNumber: 1, smallBusiness: true }

describe('OwnerModal', () => {
  beforeEach(() => vi.clearAllMocks())

  it('shows the Kleinunternehmer flag of an existing owner and sends it back under one name', async () => {
    const wrapper = mount(OwnerModal, { props: { visible: false, owner: fromApi } })
    await wrapper.setProps({ visible: true })

    expect(wrapper.find('input[type="checkbox"]').element.checked).toBe(true)
    await wrapper.find('form').trigger('submit')
    await Promise.resolve()

    const sent = ownerAPI.updateOwner.mock.calls[0][1]
    expect(sent.isSmallBusiness).toBe(true)
    expect(sent).not.toHaveProperty('smallBusiness')
  })
})

describe('OwnerModal autofill', () => {
  it('names its fields with the standard autocomplete tokens and links every label', async () => {
    const wrapper = mount(OwnerModal, { props: { visible: false, owner: null } })
    await wrapper.setProps({ visible: true })
    const token = id => wrapper.find(`#owner-${id}`).attributes('autocomplete')

    expect(token('firstName')).toBe('given-name')
    expect(token('lastName')).toBe('family-name')
    expect(token('companyName')).toBe('organization')
    expect(token('street')).toBe('address-line1')
    expect(token('postalCode')).toBe('postal-code')
    expect(token('city')).toBe('address-level2')
    expect(token('phone')).toBe('tel')
    expect(token('email')).toBe('email')
    expect(token('url')).toBe('url')
    for (const label of wrapper.findAll('label[for]')) {
      expect(wrapper.find(`#${label.attributes('for')}`).exists()).toBe(true)
    }
  })

  it('moves the house number out of an autofilled street', async () => {
    const wrapper = mount(OwnerModal, { props: { visible: false, owner: null } })
    await wrapper.setProps({ visible: true })
    const street = wrapper.find('#owner-street')
    await street.setValue('Musterstraße 12')
    await street.trigger('change')

    expect(street.element.value).toBe('Musterstraße')
    expect(wrapper.find('#owner-houseNumber').element.value).toBe('12')
  })

  it('takes heading, explanation and the cancel label from the first start', async () => {
    const wrapper = mount(OwnerModal, {
      props: { visible: true, owner: null, title: 'Ihre Firmendaten', intro: 'Stehen auf jeder Rechnung.', cancelLabel: 'Später' }
    })
    expect(wrapper.find('h2').text()).toBe('Ihre Firmendaten')
    expect(wrapper.find('[data-testid="owner-intro"]').text()).toBe('Stehen auf jeder Rechnung.')
    expect(wrapper.find('[data-testid="owner-cancel"]').text()).toBe('Später')
    await wrapper.find('[data-testid="owner-cancel"]').trigger('click')
    expect(wrapper.emitted('update:visible')).toEqual([[false]])
  })

  it('keeps its own heading and "Abbrechen" without them', () => {
    const wrapper = mount(OwnerModal, { props: { visible: true, owner: null } })
    expect(wrapper.find('[data-testid="owner-intro"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="owner-cancel"]').text()).toBe('Abbrechen')
  })
})

describe('OwnerModal company logo (#94)', () => {
  beforeEach(() => vi.clearAllMocks())

  /** Mounts the form for an owner, sets the logo through the field and saves. */
  async function saveWithLogo(owner, logoUrl, { agree = true, apply = vi.fn().mockResolvedValue(3) } = {}) {
    vi.doMock('../../utils/companyLogo.ts', () => ({ applyLogoToDefaultTemplates: apply }))
    vi.doMock('../../composables/useConfirm.ts', () => ({ askConfirm: vi.fn().mockResolvedValue(agree) }))
    vi.resetModules()
    const { default: Modal } = await import('./OwnerModal.vue')
    const { askConfirm } = await import('../../composables/useConfirm.ts')
    const wrapper = mount(Modal, { props: { visible: false, owner } })
    await wrapper.setProps({ visible: true })
    wrapper.findComponent({ name: 'OwnerLogoField' }).vm.$emit('update:modelValue', logoUrl)
    await wrapper.find('form').trigger('submit')
    await new Promise(resolve => setTimeout(resolve))
    return { askConfirm, apply, wrapper }
  }

  it('saves the logo with the company data and offers it for the default templates', async () => {
    const { askConfirm, apply } = await saveWithLogo(fromApi, '/uploads/logo.png')
    const { default: api } = await import('../../services/api/ownerService.js')
    expect(api.updateOwner.mock.calls[0][1].logoUrl).toBe('/uploads/logo.png')
    expect(askConfirm).toHaveBeenCalledOnce()
    expect(apply).toHaveBeenCalledWith('/uploads/logo.png')
  })

  it('changes no template when the user declines', async () => {
    const { askConfirm, apply } = await saveWithLogo(fromApi, '/uploads/logo.png', { agree: false })
    expect(askConfirm).toHaveBeenCalledOnce()
    expect(apply).not.toHaveBeenCalled()
  })

  it('offers to remove a removed logo from the templates too', async () => {
    const { apply } = await saveWithLogo({ ...fromApi, logoUrl: '/uploads/old.png' }, '')
    expect(apply).toHaveBeenCalledWith('')
  })

  it('asks nothing when the logo stayed the same', async () => {
    const { askConfirm, apply } = await saveWithLogo({ ...fromApi, logoUrl: '/uploads/old.png' }, '/uploads/old.png')
    expect(askConfirm).not.toHaveBeenCalled()
    expect(apply).not.toHaveBeenCalled()
  })
})
