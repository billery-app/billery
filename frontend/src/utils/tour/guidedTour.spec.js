import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  GUIDED_STEPS,
  GUIDED_TASK_COUNT,
  TOUR_CLEANUP_EVENT,
  cleanupGuidedTourData,
  guidedTourState,
  hasGuidedRecordsToClean,
  nextGuidedStep,
  notifyArticleCreated,
  notifyCustomerCreated,
  notifyDocumentConverted,
  notifyDocumentCreated,
  notifyOwnerCreated,
  notifyServiceCreated,
  prevGuidedStep,
  resolveGuidedTargetSelectors,
  startGuidedTour,
  stopGuidedTour,
  toggleGuidedCollapsed
} from './guidedTour.ts'

const flush = () => new Promise(resolve => setTimeout(resolve, 0))

function fakeRouter(path = '/', query = {}) {
  return {
    currentRoute: { value: { path, query } },
    push: vi.fn()
  }
}

afterEach(() => {
  stopGuidedTour()
})

describe('guidedTour (#78)', () => {
  it('walks through owner → customer → article → linked service → offer → invoice without auto-navigating', async () => {
    const router = fakeRouter('/')
    const onEnd = vi.fn()
    const ownersApi = { getOwners: vi.fn().mockResolvedValue({ data: [] }) }

    startGuidedTour(router, { onEnd, ownersApi })
    await flush()

    expect(guidedTourState.active).toBe(true)
    expect(guidedTourState.stepIndex).toBe(0)
    expect(GUIDED_TASK_COUNT).toBe(6)
    expect(router.push).not.toHaveBeenCalled()

    // Step 1 → Step 2
    notifyOwnerCreated({ id: 3, companyName: 'Muster GmbH' })
    expect(guidedTourState.createdOwner).toEqual({ id: 3, name: 'Muster GmbH' })
    expect(guidedTourState.stepIndex).toBe(1)

    // Step 2 → Step 3
    notifyCustomerCreated({ id: 8, firstName: 'Erika', lastName: 'Kunde' })
    expect(guidedTourState.createdCustomer).toEqual({ id: 8, name: 'Erika Kunde' })
    expect(guidedTourState.stepIndex).toBe(2)

    // Step 3 → Step 4
    notifyArticleCreated({ id: 12, name: 'Eiche-Parkett' })
    expect(guidedTourState.createdArticle).toEqual({ id: 12, name: 'Eiche-Parkett' })
    expect(guidedTourState.stepIndex).toBe(3)

    // Step 4 → Step 5
    notifyServiceCreated({ id: 24, name: 'Parkett verlegen', articleId: 12 })
    expect(guidedTourState.createdService).toEqual({ id: 24, name: 'Parkett verlegen', articleId: 12 })
    expect(guidedTourState.stepIndex).toBe(4)

    // Non-offer documents do not advance Step 5
    notifyDocumentCreated({ id: 50, documentTypeId: 1, invoiceNumber: 'RE-1' })
    expect(guidedTourState.stepIndex).toBe(4)

    // Step 5 → Step 6
    notifyDocumentCreated({ id: 51, documentTypeId: 2, invoiceNumber: 'AN-2026-001' })
    expect(guidedTourState.createdOffer).toEqual({ id: 51, invoiceNumber: 'AN-2026-001' })
    expect(guidedTourState.stepIndex).toBe(5)

    // Non-invoice conversions do not advance Step 6
    notifyDocumentConverted({ targetId: 60, targetType: 2, invoiceNumber: 'AN-2' })
    expect(guidedTourState.stepIndex).toBe(5)

    // Step 6 → Done
    notifyDocumentConverted({ targetId: 61, targetType: 1, invoiceNumber: '' })
    expect(guidedTourState.convertedInvoice).toEqual({ id: 61, invoiceNumber: '' })
    expect(guidedTourState.stepIndex).toBe(6)
    expect(hasGuidedRecordsToClean()).toBe(true)

    // Never hijacked the router in any step
    expect(router.push).not.toHaveBeenCalled()

    // Cleanup removes selected IDs via API and broadcasts event
    const eventListener = vi.fn()
    window.addEventListener(TOUR_CLEANUP_EVENT, eventListener)
    const cleanupApi = {
      cleanup: vi.fn().mockResolvedValue({
        invoice: true,
        offer: true,
        service: true,
        article: true,
        customer: true,
        owner: false
      })
    }
    const ok = await cleanupGuidedTourData(
      { documents: true, service: true, article: true, customer: true, owner: false },
      cleanupApi
    )
    window.removeEventListener(TOUR_CLEANUP_EVENT, eventListener)

    expect(ok).toBe(true)
    expect(cleanupApi.cleanup).toHaveBeenCalledWith({
      invoiceId: 61,
      offerId: 51,
      serviceId: 24,
      articleId: 12,
      customerId: 8,
      ownerId: null
    })
    expect(guidedTourState.convertedInvoice).toBeNull()
    expect(guidedTourState.createdOffer).toBeNull()
    expect(guidedTourState.createdOwner).toEqual({ id: 3, name: 'Muster GmbH' })
    expect(eventListener).toHaveBeenCalledOnce()

    expect(onEnd).not.toHaveBeenCalled()
    stopGuidedTour()
    expect(guidedTourState.active).toBe(false)
    expect(onEnd).toHaveBeenCalledOnce()
  })

  it('auto-completes step 1 when an owner already exists and starts at customer creation', async () => {
    const ownersApi = { getOwners: vi.fn().mockResolvedValue({ data: [{ id: 1, companyName: 'Existing' }] }) }
    startGuidedTour(fakeRouter('/'), { ownersApi })
    await flush()

    expect(guidedTourState.ownerExistedBefore).toBe(true)
    expect(guidedTourState.stepIndex).toBe(1)

    prevGuidedStep()
    expect(guidedTourState.stepIndex).toBe(1)
  })

  it('highlights navigation links and tabs until the user switches there themselves', () => {
    expect(resolveGuidedTargetSelectors('setup-owner', '/', null)).toContain('[data-tour="nav-settings"]')
    expect(resolveGuidedTargetSelectors('setup-owner', '/settings', null)).toEqual(['[data-testid="settings-group-company"]'])
    expect(resolveGuidedTargetSelectors('setup-owner', '/settings/group/company', null)).toEqual(['[data-testid="settings-card-owners"]'])
    expect(resolveGuidedTargetSelectors('setup-owner', '/owners', null)).toContain('[data-tour="owner-new"]')

    expect(resolveGuidedTargetSelectors('create-customer', '/owners', null)).toContain('[data-tour="nav-customers"]')
    expect(resolveGuidedTargetSelectors('create-customer', '/customers', null)).toContain('[data-tour="customer-new"]')

    expect(resolveGuidedTargetSelectors('create-service', '/articles-services', 'articles')).toContain('[data-tour="catalog-tab-services"]')
    expect(resolveGuidedTargetSelectors('create-service', '/articles-services', 'services')).toContain('[data-tour="service-linked-article"]')

    expect(resolveGuidedTargetSelectors('create-offer', '/invoices', 'invoice')).toContain('[data-tour="doc-tab-offer"]')
    expect(resolveGuidedTargetSelectors('create-offer', '/invoices', 'offer')).toContain('[data-tour="item-suggestions"]')

    expect(resolveGuidedTargetSelectors('done', '/invoices', 'offer')).toContain('[data-tour="doc-tab-invoice"]')
    expect(resolveGuidedTargetSelectors('done', '/invoices', 'invoice')).toContain('[data-tour="doc-pdf"]')
  })

  it('supports manual skipping, collapsing, and ignores events when inactive', () => {
    notifyArticleCreated({ id: 1, name: 'Ignored' })
    expect(guidedTourState.active).toBe(false)

    startGuidedTour(fakeRouter('/'), { ownersApi: { getOwners: vi.fn().mockResolvedValue({ data: [] }) } })
    toggleGuidedCollapsed()
    expect(guidedTourState.collapsed).toBe(true)

    nextGuidedStep()
    expect(guidedTourState.stepIndex).toBe(1)
    prevGuidedStep()
    expect(guidedTourState.stepIndex).toBe(0)

    for (let i = 0; i < GUIDED_STEPS.length; i++) {
      nextGuidedStep()
    }
    expect(guidedTourState.active).toBe(false)
  })
})
