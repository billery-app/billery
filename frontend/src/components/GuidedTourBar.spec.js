import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import GuidedTourBar from './GuidedTourBar.vue'
import {
  guidedTourState,
  notifyArticleCreated,
  notifyDocumentConverted,
  notifyDocumentCreated,
  notifyServiceCreated,
  startGuidedTour,
  stopGuidedTour
} from '../utils/guidedTour.ts'

function fakeRouter() {
  const router = {
    currentRoute: { value: { path: '/', query: {} } },
    push: vi.fn(async target => {
      router.currentRoute.value = { path: target.path, query: target.query || {} }
    })
  }
  return router
}

afterEach(() => {
  stopGuidedTour()
  document.body.innerHTML = ''
})

describe('GuidedTourBar (#78)', () => {
  it('stays hidden until the interactive walkthrough is started', () => {
    const wrapper = mount(GuidedTourBar)
    expect(wrapper.find('[data-testid="guided-tour-bar"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows step progress, interpolates created names, and highlights visible targets', async () => {
    const targetBtn = document.createElement('button')
    targetBtn.setAttribute('data-tour', 'catalog-new')
    targetBtn.getClientRects = () => [{}]
    document.body.appendChild(targetBtn)

    const router = fakeRouter()
    startGuidedTour(router)
    const wrapper = mount(GuidedTourBar, { attachTo: document.body })
    await wrapper.vm.$nextTick()

    expect(wrapper.find('[data-testid="guided-tour-progress"]').text()).toBe('Schritt 1 von 4')
    expect(wrapper.find('[data-testid="guided-tour-title"]').text()).toBe('Artikel anlegen')
    expect(targetBtn.classList.contains('billery-guided-target')).toBe(true)

    notifyArticleCreated({ id: 7, name: 'Eiche-Parkett' })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="guided-tour-progress"]').text()).toBe('Schritt 2 von 4')
    expect(wrapper.find('[data-testid="guided-tour-description"]').text()).toContain('Eiche-Parkett')

    notifyServiceCreated({ id: 9, name: 'Montage', articleId: 7 })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="guided-tour-description"]').text()).toContain('Eiche-Parkett')
    expect(wrapper.find('[data-testid="guided-tour-description"]').text()).toContain('Montage')

    notifyDocumentCreated({ id: 42, documentTypeId: 2, invoiceNumber: 'AN-1' })
    await wrapper.vm.$nextTick()
    const openOfferBtn = wrapper.find('[data-testid="guided-tour-quick-action"]')
    expect(openOfferBtn.exists()).toBe(true)
    await openOfferBtn.trigger('click')
    expect(router.push).toHaveBeenLastCalledWith({ path: '/invoices', query: { type: 'offer', view: '42' } })

    notifyDocumentConverted({ targetId: 88, targetType: 1, invoiceNumber: '' })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-testid="guided-tour-progress"]').text()).toBe('Geschafft')
    await wrapper.find('[data-testid="guided-tour-done"]').trigger('click')
    expect(guidedTourState.active).toBe(false)
    expect(targetBtn.classList.contains('billery-guided-target')).toBe(false)
    wrapper.unmount()
  })

  it('collapses and expands on toggle', async () => {
    startGuidedTour(fakeRouter())
    const wrapper = mount(GuidedTourBar)
    expect(wrapper.find('[data-testid="guided-tour-description"]').exists()).toBe(true)

    await wrapper.find('[data-testid="guided-tour-toggle"]').trigger('click')
    expect(wrapper.find('[data-testid="guided-tour-description"]').exists()).toBe(false)

    await wrapper.find('[data-testid="guided-tour-toggle"]').trigger('click')
    expect(wrapper.find('[data-testid="guided-tour-description"]').exists()).toBe(true)
    wrapper.unmount()
  })
})
