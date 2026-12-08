import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { routeLocationKey } from 'vue-router'
import GuidedTourBar from './GuidedTourBar.vue'
import tourService from '../../services/tour/tourService.js'
import {
  guidedTourState,
  notifyArticleCreated,
  notifyCustomerCreated,
  notifyDocumentConverted,
  notifyDocumentCreated,
  notifyOwnerCreated,
  notifyServiceCreated,
  startGuidedTour,
  stopGuidedTour
} from '../../utils/tour/guidedTour.ts'

vi.mock('../../services/tour/tourService.js', () => ({
  default: {
    state: vi.fn(),
    save: vi.fn(),
    cleanup: vi.fn()
  }
}))

const noOwners = { getOwners: vi.fn().mockResolvedValue({ data: [] }) }

afterEach(() => {
  vi.clearAllMocks()
  stopGuidedTour()
  document.body.innerHTML = ''
})

describe('GuidedTourBar (#78)', () => {
  it('stays hidden until the interactive walkthrough is started', () => {
    const wrapper = mount(GuidedTourBar)
    expect(wrapper.find('[data-testid="guided-tour-bar"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('guides manual tab switching, tracks all 6 steps, and lets the user delete practice data at the end', async () => {
    document.body.innerHTML = `
      <div class="articles-services" data-tour-active-tab="articles">
        <button data-tour="catalog-tab-services">Leistungen</button>
        <button data-tour="catalog-new">+ Neue Leistung</button>
      </div>
    `
    for (const el of document.body.querySelectorAll('button')) {
      el.getClientRects = () => [{}]
    }

    startGuidedTour(null, { ownersApi: noOwners })
    await flushPromises()

    const wrapper = mount(GuidedTourBar, {
      attachTo: document.body,
      global: { provide: { [routeLocationKey]: { path: '/articles-services' } } }
    })
    await wrapper.vm.$nextTick()

    expect(wrapper.find('[data-testid="guided-tour-progress"]').text()).toBe('Schritt 1 von 6')
    expect(wrapper.find('[data-testid="guided-tour-nav-hint"]').text()).toContain('Einstellungen')

    notifyOwnerCreated({ id: 1, companyName: 'Muster GmbH' })
    notifyCustomerCreated({ id: 2, firstName: 'Erika', lastName: 'Kunde' })
    notifyArticleCreated({ id: 7, name: 'Eiche-Parkett' })
    await wrapper.vm.$nextTick()

    // Now on Step 4 (create-service), still on the articles tab → highlights the Services tab itself!
    expect(wrapper.find('[data-testid="guided-tour-progress"]').text()).toBe('Schritt 4 von 6')
    expect(wrapper.find('[data-testid="guided-tour-nav-hint"]').text()).toContain('Leistungen')
    expect(document.querySelector('[data-tour="catalog-tab-services"]').classList.contains('billery-guided-target')).toBe(true)

    notifyServiceCreated({ id: 9, name: 'Montage', articleId: 7 })
    notifyDocumentCreated({ id: 42, documentTypeId: 2, invoiceNumber: 'AN-1' })
    notifyDocumentConverted({ targetId: 88, targetType: 1, invoiceNumber: '' })
    await wrapper.vm.$nextTick()

    // Completion screen shows cleanup panel with documents/service/article/customer checked and owner unchecked
    expect(wrapper.find('[data-testid="guided-tour-progress"]').text()).toBe('Geschafft')
    expect(wrapper.find('[data-testid="guided-tour-cleanup-panel"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="cleanup-documents"]').element.checked).toBe(true)
    expect(wrapper.find('[data-testid="cleanup-customer"]').element.checked).toBe(true)
    expect(wrapper.find('[data-testid="cleanup-owner"]').element.checked).toBe(false)

    // Unchecking documents disables customer deletion (customer still has documents)
    await wrapper.find('[data-testid="cleanup-documents"]').setValue(false)
    expect(wrapper.find('[data-testid="cleanup-customer"]').element.disabled).toBe(true)
    await wrapper.find('[data-testid="cleanup-documents"]').setValue(true)
    await wrapper.find('[data-testid="cleanup-customer"]').setValue(true)

    tourService.cleanup.mockResolvedValue({
      invoice: true,
      offer: true,
      service: true,
      article: true,
      customer: true,
      owner: false
    })
    await wrapper.find('[data-testid="guided-tour-cleanup"]').trigger('click')
    await flushPromises()

    expect(tourService.cleanup).toHaveBeenCalledWith({
      invoiceId: 88,
      offerId: 42,
      serviceId: 9,
      articleId: 7,
      customerId: 2,
      ownerId: null
    })

    await wrapper.find('[data-testid="guided-tour-done"]').trigger('click')
    expect(guidedTourState.active).toBe(false)
    wrapper.unmount()
  })

  it('collapses and expands on toggle', async () => {
    startGuidedTour(null, { ownersApi: noOwners })
    await flushPromises()
    const wrapper = mount(GuidedTourBar)
    expect(wrapper.find('[data-testid="guided-tour-description"]').exists()).toBe(true)

    await wrapper.find('[data-testid="guided-tour-toggle"]').trigger('click')
    expect(wrapper.find('[data-testid="guided-tour-description"]').exists()).toBe(false)

    await wrapper.find('[data-testid="guided-tour-toggle"]').trigger('click')
    expect(wrapper.find('[data-testid="guided-tour-description"]').exists()).toBe(true)
    wrapper.unmount()
  })
})
