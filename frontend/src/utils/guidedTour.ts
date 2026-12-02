import { reactive } from 'vue'
import type { Router } from 'vue-router'
import { INVOICE, OFFER } from '../data/documentTypes.ts'
import { ACCEPTED } from './documentStatus.ts'

/**
 * Interactive first-steps walkthrough (#78): guides a user through the real end-to-end flow
 * without blocking forms or modals —
 *   1. create an article,
 *   2. create a service linked to that article,
 *   3. create an offer with the article and adopt the linked service suggestion (#79),
 *   4. accept the offer and convert it into an invoice draft,
 *   5. inspect the invoice draft and its PDF preview (without issuing — GoBD-safe).
 *
 * Each step advances automatically as soon as the matching action succeeds, and can also be
 * skipped, revisited or closed at any time.
 */

export type GuidedStepId =
  | 'create-article'
  | 'create-service'
  | 'create-offer'
  | 'convert-to-invoice'
  | 'done'

export interface GuidedRouteTarget {
  path: string
  query?: Record<string, string>
}

export interface GuidedStepDefinition {
  id: GuidedStepId
  route: GuidedRouteTarget
  /** Ordered selectors; the first visible element receives the subtle highlight ring. */
  targets: readonly string[]
}

export const GUIDED_STEPS: readonly GuidedStepDefinition[] = [
  {
    id: 'create-article',
    route: { path: '/articles-services', query: { tab: 'articles' } },
    targets: ['[data-tour="item-form-save"]', '[data-tour="catalog-new"]']
  },
  {
    id: 'create-service',
    route: { path: '/articles-services', query: { tab: 'services' } },
    targets: ['[data-tour="service-linked-article"]', '[data-tour="catalog-new"]']
  },
  {
    id: 'create-offer',
    route: { path: '/invoices', query: { type: 'offer' } },
    targets: [
      '[data-tour="item-suggestions"]',
      '[data-tour="doc-item-selector"]',
      '[data-tour="document-new"]'
    ]
  },
  {
    id: 'convert-to-invoice',
    route: { path: '/invoices', query: { type: 'offer' } },
    targets: [
      '[data-tour="doc-action-to-invoice"]',
      `[data-tour="doc-action-status-${ACCEPTED}"]`,
      '[data-tour="guided-offer-row"]'
    ]
  },
  {
    id: 'done',
    route: { path: '/invoices', query: { type: 'invoice' } },
    targets: ['[data-tour="doc-pdf"]', '[data-tour="guided-invoice-row"]']
  }
]

/** Number of interactive levels before the completion screen. */
export const GUIDED_TASK_COUNT = GUIDED_STEPS.length - 1

export interface GuidedTourState {
  active: boolean
  stepIndex: number
  collapsed: boolean
  createdArticle: { id: number; name: string } | null
  createdService: { id: number; name: string; articleId: number | null } | null
  createdOffer: { id: number; invoiceNumber: string } | null
  convertedInvoice: { id: number; invoiceNumber: string } | null
}

export const guidedTourState = reactive<GuidedTourState>({
  active: false,
  stepIndex: 0,
  collapsed: false,
  createdArticle: null,
  createdService: null,
  createdOffer: null,
  convertedInvoice: null
})

let boundRouter: Router | null = null
let onEndCallback: (() => void) | null = null

function isCurrentRoute(router: Router, target: GuidedRouteTarget): boolean {
  const current = router.currentRoute.value
  if (current.path !== target.path) return false
  return Object.entries(target.query || {}).every(([key, value]) => current.query[key] === value)
}

async function navigateTo(target: GuidedRouteTarget): Promise<void> {
  if (!boundRouter) return
  if (isCurrentRoute(boundRouter, target)) return
  try {
    await boundRouter.push(target)
  } catch {
    // A refused navigation leaves the app where it is; the guide stays open and usable.
  }
}

export function currentGuidedStep(): GuidedStepDefinition {
  return GUIDED_STEPS[guidedTourState.stepIndex] ?? GUIDED_STEPS[0]
}

export function startGuidedTour(
  router: Router,
  options: { onEnd?: () => void } = {}
): GuidedTourState {
  boundRouter = router
  onEndCallback = options.onEnd || null
  guidedTourState.active = true
  guidedTourState.stepIndex = 0
  guidedTourState.collapsed = false
  guidedTourState.createdArticle = null
  guidedTourState.createdService = null
  guidedTourState.createdOffer = null
  guidedTourState.convertedInvoice = null
  void navigateTo(GUIDED_STEPS[0].route)
  return guidedTourState
}

export function stopGuidedTour(): void {
  if (!guidedTourState.active) return
  guidedTourState.active = false
  guidedTourState.collapsed = false
  const callback = onEndCallback
  onEndCallback = null
  boundRouter = null
  if (callback) callback()
}

export async function goToGuidedStep(index: number): Promise<void> {
  if (!guidedTourState.active) return
  if (index >= GUIDED_STEPS.length) {
    stopGuidedTour()
    return
  }
  if (index < 0) return
  guidedTourState.stepIndex = index
  await navigateTo(GUIDED_STEPS[index].route)
}

export async function nextGuidedStep(): Promise<void> {
  await goToGuidedStep(guidedTourState.stepIndex + 1)
}

export async function prevGuidedStep(): Promise<void> {
  await goToGuidedStep(guidedTourState.stepIndex - 1)
}

export function toggleGuidedCollapsed(): void {
  guidedTourState.collapsed = !guidedTourState.collapsed
}

/** Opens the offer created in step 3 in the document view dialog. */
export async function openGuidedOffer(): Promise<void> {
  if (!guidedTourState.active || !guidedTourState.createdOffer) return
  await navigateTo({
    path: '/invoices',
    query: { type: 'offer', view: String(guidedTourState.createdOffer.id) }
  })
}

/** Opens the invoice draft created in step 4 so the user can check its PDF preview. */
export async function openGuidedInvoice(): Promise<void> {
  if (!guidedTourState.active || !guidedTourState.convertedInvoice) return
  await navigateTo({
    path: '/invoices',
    query: { type: 'invoice', view: String(guidedTourState.convertedInvoice.id) }
  })
}

/** Reports that an article was saved in the catalog (advances step 1 → step 2). */
export function notifyArticleCreated(article?: { id?: number | null; name?: string | null } | null): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'create-article') return
  const id = Number(article?.id)
  guidedTourState.createdArticle = {
    id: Number.isFinite(id) && id > 0 ? id : 0,
    name: (article?.name || '').trim()
  }
  void goToGuidedStep(1)
}

/** Reports that a service was saved in the catalog (advances step 2 → step 3). */
export function notifyServiceCreated(
  service?: { id?: number | null; name?: string | null; articleId?: number | null } | null
): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'create-service') return
  const id = Number(service?.id)
  const linked = Number(service?.articleId)
  guidedTourState.createdService = {
    id: Number.isFinite(id) && id > 0 ? id : 0,
    name: (service?.name || '').trim(),
    articleId: Number.isFinite(linked) && linked > 0 ? linked : null
  }
  void goToGuidedStep(2)
}

/** Reports that a document was created (an offer advances step 3 → step 4). */
export function notifyDocumentCreated(
  doc?: { id?: number | null; documentTypeId?: number | null; invoiceNumber?: string | null } | null
): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'create-offer') return
  if (Number(doc?.documentTypeId) !== OFFER) return
  const id = Number(doc?.id)
  if (!Number.isFinite(id) || id <= 0) return
  guidedTourState.createdOffer = {
    id,
    invoiceNumber: (doc?.invoiceNumber || '').trim()
  }
  void goToGuidedStep(3)
}

/** Reports that an offer was converted into an invoice draft (advances step 4 → done). */
export function notifyDocumentConverted(result?: {
  targetId?: number | null
  targetType?: number | null
  invoiceNumber?: string | null
} | null): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'convert-to-invoice') return
  if (Number(result?.targetType) !== INVOICE) return
  const id = Number(result?.targetId)
  guidedTourState.convertedInvoice = {
    id: Number.isFinite(id) && id > 0 ? id : 0,
    invoiceNumber: (result?.invoiceNumber || '').trim()
  }
  void goToGuidedStep(4)
}
