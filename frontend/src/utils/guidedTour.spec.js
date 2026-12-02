import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  GUIDED_STEPS,
  GUIDED_TASK_COUNT,
  guidedTourState,
  nextGuidedStep,
  notifyArticleCreated,
  notifyDocumentConverted,
  notifyDocumentCreated,
  notifyServiceCreated,
  openGuidedInvoice,
  openGuidedOffer,
  prevGuidedStep,
  startGuidedTour,
  stopGuidedTour,
  toggleGuidedCollapsed
} from './guidedTour.ts'

function fakeRouter(path = '/', query = {}) {
  const router = {
    currentRoute: { value: { path, query } },
    push: vi.fn(async target => {
      router.currentRoute.value = { path: target.path, query: target.query || {} }
    })
  }
  return router
}

afterEach(() => {
  stopGuidedTour()
})

describe('guidedTour (#78)', () => {
  it('advances automatically through article → linked service → offer → invoice draft', async () => {
    const router = fakeRouter('/')
    const onEnd = vi.fn()

    startGuidedTour(router, { onEnd })
    expect(guidedTourState.active).toBe(true)
    expect(guidedTourState.stepIndex).toBe(0)
    expect(GUIDED_TASK_COUNT).toBe(4)
    expect(router.push).toHaveBeenLastCalledWith(GUIDED_STEPS[0].route)

    // Step 1 → Step 2
    notifyArticleCreated({ id: 12, name: 'Eiche-Parkett' })
    expect(guidedTourState.createdArticle).toEqual({ id: 12, name: 'Eiche-Parkett' })
    expect(guidedTourState.stepIndex).toBe(1)
    expect(router.push).toHaveBeenLastCalledWith({ path: '/articles-services', query: { tab: 'services' } })

    // Step 2 → Step 3
    notifyServiceCreated({ id: 24, name: 'Parkett verlegen', articleId: 12 })
    expect(guidedTourState.createdService).toEqual({ id: 24, name: 'Parkett verlegen', articleId: 12 })
    expect(guidedTourState.stepIndex).toBe(2)
    expect(router.push).toHaveBeenLastCalledWith({ path: '/invoices', query: { type: 'offer' } })

    // Non-offer documents do not advance Step 3
    notifyDocumentCreated({ id: 50, documentTypeId: 1, invoiceNumber: 'RE-1' })
    expect(guidedTourState.stepIndex).toBe(2)

    // Step 3 → Step 4
    notifyDocumentCreated({ id: 51, documentTypeId: 2, invoiceNumber: 'AN-2026-001' })
    expect(guidedTourState.createdOffer).toEqual({ id: 51, invoiceNumber: 'AN-2026-001' })
    expect(guidedTourState.stepIndex).toBe(3)

    // Quick-opening the created offer passes ?view=51
    await openGuidedOffer()
    expect(router.push).toHaveBeenLastCalledWith({ path: '/invoices', query: { type: 'offer', view: '51' } })

    // Non-invoice conversions do not advance Step 4
    notifyDocumentConverted({ targetId: 60, targetType: 2, invoiceNumber: 'AN-2' })
    expect(guidedTourState.stepIndex).toBe(3)

    // Step 4 → Done
    notifyDocumentConverted({ targetId: 61, targetType: 1, invoiceNumber: '' })
    expect(guidedTourState.convertedInvoice).toEqual({ id: 61, invoiceNumber: '' })
    expect(guidedTourState.stepIndex).toBe(4)
    expect(router.push).toHaveBeenLastCalledWith({ path: '/invoices', query: { type: 'invoice' } })

    // Quick-opening the created invoice draft passes ?view=61
    await openGuidedInvoice()
    expect(router.push).toHaveBeenLastCalledWith({ path: '/invoices', query: { type: 'invoice', view: '61' } })

    expect(onEnd).not.toHaveBeenCalled()
    stopGuidedTour()
    expect(guidedTourState.active).toBe(false)
    expect(onEnd).toHaveBeenCalledOnce()
  })

  it('supports manual skipping, going back, collapsing, and ignores events when inactive', async () => {
    const router = fakeRouter('/')
    notifyArticleCreated({ id: 1, name: 'Ignored' })
    expect(guidedTourState.active).toBe(false)

    startGuidedTour(router)
    toggleGuidedCollapsed()
    expect(guidedTourState.collapsed).toBe(true)

    await nextGuidedStep()
    expect(guidedTourState.stepIndex).toBe(1)
    await prevGuidedStep()
    expect(guidedTourState.stepIndex).toBe(0)

    for (let i = 0; i < GUIDED_STEPS.length; i++) {
      await nextGuidedStep()
    }
    expect(guidedTourState.active).toBe(false)
  })
})
