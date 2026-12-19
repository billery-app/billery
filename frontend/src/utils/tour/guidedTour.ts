import { reactive } from 'vue'
import type { Router } from 'vue-router'
import { INVOICE, OFFER } from '../../data/documentTypes.ts'
import { ACCEPTED } from '../documents/documentStatus.ts'
import ownerAPI from '../../services/api/ownerService.js'
import tourService from '../../services/tour/tourService.js'
import { tourMarker } from '../../services/tour/tourMarker.js'
import { customerDisplayName, type NamedCustomer } from '../customerName.ts'

/**
 * Interactive onboarding walkthrough (#78): directly linked from the introductory tour, guiding
 * the user end-to-end without taking over navigation or tab switching:
 *   1. set up company owner (auto-completed when an owner already exists),
 *   2. create the first customer,
 *   3. create an article in Katalog → Artikel,
 *   4. switch to Katalog → Leistungen and create a service linked to that article,
 *   5. switch to Dokumente → Angebote, create an offer with the article and adopt the suggestion (#79),
 *   6. accept the offer and convert it into an invoice draft,
 *   7. switch to Dokumente → Rechnungen, preview the PDF, and optionally hard-delete practice data.
 */

export const TOUR_CLEANUP_EVENT = 'billery:tour-cleaned-up'

export type GuidedStepId =
  | 'setup-owner'
  | 'create-customer'
  | 'create-article'
  | 'create-service'
  | 'create-offer'
  | 'convert-to-invoice'
  | 'done'

export interface GuidedStepDefinition {
  id: GuidedStepId
  /** Expected route path for this step (used to guide the user manually, never auto-navigated). */
  expectedPath: string
  /** Expected tab value on the page, when the page has tabs (`data-tour-active-tab`). */
  expectedTab?: string
}

export const GUIDED_STEPS: readonly GuidedStepDefinition[] = [
  { id: 'setup-owner', expectedPath: '/owners' },
  { id: 'create-customer', expectedPath: '/customers' },
  { id: 'create-article', expectedPath: '/articles-services', expectedTab: 'articles' },
  { id: 'create-service', expectedPath: '/articles-services', expectedTab: 'services' },
  { id: 'create-offer', expectedPath: '/invoices', expectedTab: 'offer' },
  { id: 'convert-to-invoice', expectedPath: '/invoices', expectedTab: 'offer' },
  { id: 'done', expectedPath: '/invoices', expectedTab: 'invoice' }
]

/** Number of actionable levels before the completion & cleanup screen. */
export const GUIDED_TASK_COUNT = GUIDED_STEPS.length - 1

export interface GuidedRecordRef {
  id: number
  name: string
}

export interface GuidedTourState {
  active: boolean
  stepIndex: number
  collapsed: boolean
  ownerExistedBefore: boolean
  createdOwner: GuidedRecordRef | null
  createdCustomer: GuidedRecordRef | null
  createdArticle: GuidedRecordRef | null
  createdService: { id: number; name: string; articleId: number | null } | null
  createdOffer: { id: number; invoiceNumber: string } | null
  convertedInvoice: { id: number; invoiceNumber: string } | null
  cleaningUp: boolean
  cleanedUp: boolean
  cleanupError: string | null
}

export const guidedTourState = reactive<GuidedTourState>({
  active: false,
  stepIndex: 0,
  collapsed: false,
  ownerExistedBefore: false,
  createdOwner: null,
  createdCustomer: null,
  createdArticle: null,
  createdService: null,
  createdOffer: null,
  convertedInvoice: null,
  cleaningUp: false,
  cleanedUp: false,
  cleanupError: null
})

export interface CleanupSelection {
  documents: boolean
  service: boolean
  article: boolean
  customer: boolean
  owner: boolean
}

interface OwnersApiLike {
  getOwners(): Promise<{ data: unknown }>
}

interface CleanupApiLike {
  cleanup(payload: {
    invoiceId?: number | null
    offerId?: number | null
    serviceId?: number | null
    articleId?: number | null
    customerId?: number | null
    ownerId?: number | null
  }): Promise<{
    invoice: boolean
    offer: boolean
    service: boolean
    article: boolean
    customer: boolean
    owner: boolean
  }>
}

let onEndCallback: (() => void) | null = null
let startGeneration = 0

export function currentGuidedStep(): GuidedStepDefinition {
  return GUIDED_STEPS[guidedTourState.stepIndex] ?? GUIDED_STEPS[0]
}

/**
 * Returns the ordered CSS selectors to highlight for the current step, page and active tab.
 * Never switches routes or tabs automatically: when the user is elsewhere, it highlights the
 * navigation link or tab button so they learn where everything lives.
 */
export function resolveGuidedTargetSelectors(
  stepId: GuidedStepId,
  currentPath: string,
  activeTab: string | null
): readonly string[] {
  switch (stepId) {
    case 'setup-owner':
      if (currentPath === '/owners') {
        return ['[data-tour="owner-form-save"]', '[data-tour="owner-new"]']
      }
      if (currentPath === '/settings') return ['[data-testid="settings-group-company"]']
      if (currentPath === '/settings/group/company') return ['[data-testid="settings-card-owners"]']
      return ['[data-tour="nav-settings"]', '[data-tour="nav-mobile-settings"]']

    case 'create-customer':
      if (currentPath === '/customers') {
        return ['[data-tour="customer-form-save"]', '[data-tour="customer-new"]']
      }
      return ['[data-tour="nav-customers"]', '[data-tour="nav-mobile-customers"]']

    case 'create-article':
      if (currentPath !== '/articles-services') {
        return ['[data-tour="nav-catalog"]', '[data-tour="nav-mobile-catalog"]']
      }
      if (activeTab !== 'articles') {
        return ['[data-tour="catalog-tab-articles"]', '[data-tour="catalog-picker"]']
      }
      return ['[data-tour="item-form-save"]', '[data-tour="catalog-new"]']

    case 'create-service':
      if (currentPath !== '/articles-services') {
        return ['[data-tour="nav-catalog"]', '[data-tour="nav-mobile-catalog"]']
      }
      if (activeTab !== 'services') {
        return ['[data-tour="catalog-tab-services"]', '[data-tour="catalog-picker"]']
      }
      return ['[data-tour="service-linked-article"]', '[data-tour="item-form-save"]', '[data-tour="catalog-new"]']

    case 'create-offer':
      if (currentPath !== '/invoices') {
        return ['[data-tour="nav-documents"]', '[data-tour="nav-mobile-documents"]']
      }
      if (activeTab !== 'offer') {
        return ['[data-tour="doc-tab-offer"]', '[data-tour="doc-type-picker"]']
      }
      return ['[data-tour="item-suggestions"]', '[data-tour="doc-item-selector"]', '[data-tour="document-new"]']

    case 'convert-to-invoice':
      if (currentPath !== '/invoices') {
        return ['[data-tour="nav-documents"]', '[data-tour="nav-mobile-documents"]']
      }
      if (activeTab !== 'offer') {
        return ['[data-tour="doc-tab-offer"]', '[data-tour="doc-type-picker"]']
      }
      return [
        '[data-tour="convert-confirm"]',
        '[data-tour="doc-action-to-invoice"]',
        `[data-tour="doc-action-status-${ACCEPTED}"]`,
        '[data-tour="guided-offer-row"]'
      ]

    case 'done':
      if (currentPath !== '/invoices') {
        return ['[data-tour="nav-documents"]', '[data-tour="nav-mobile-documents"]']
      }
      if (activeTab !== 'invoice') {
        return ['[data-tour="doc-tab-invoice"]', '[data-tour="doc-type-picker"]']
      }
      return ['[data-tour="doc-pdf"]', '[data-tour="guided-invoice-row"]']
  }
}

export function hasGuidedRecordsToClean(): boolean {
  return Boolean(
    guidedTourState.convertedInvoice?.id ||
      guidedTourState.createdOffer?.id ||
      guidedTourState.createdService?.id ||
      guidedTourState.createdArticle?.id ||
      guidedTourState.createdCustomer?.id ||
      guidedTourState.createdOwner?.id
  )
}

/**
 * Starts the interactive walkthrough without moving the user away from their current page.
 * If an owner already exists, step 1 (owner setup) is marked complete automatically so the user
 * starts directly at step 2 (first customer).
 */
export function startGuidedTour(
  _router?: Router | null,
  options: { onEnd?: () => void; ownersApi?: OwnersApiLike } = {}
): GuidedTourState {
  startGeneration += 1
  const generation = startGeneration
  onEndCallback = options.onEnd || null
  guidedTourState.active = true
  tourMarker.active = true
  guidedTourState.stepIndex = 0
  guidedTourState.collapsed = false
  guidedTourState.ownerExistedBefore = false
  guidedTourState.createdOwner = null
  guidedTourState.createdCustomer = null
  guidedTourState.createdArticle = null
  guidedTourState.createdService = null
  guidedTourState.createdOffer = null
  guidedTourState.convertedInvoice = null
  guidedTourState.cleaningUp = false
  guidedTourState.cleanedUp = false
  guidedTourState.cleanupError = null

  const ownersApi = options.ownersApi || ownerAPI
  void ownersApi
    .getOwners()
    .then(response => {
      if (generation !== startGeneration || !guidedTourState.active) return
      const list = response?.data
      if (Array.isArray(list) && list.length > 0 && guidedTourState.stepIndex === 0) {
        guidedTourState.ownerExistedBefore = true
        guidedTourState.stepIndex = 1
      }
    })
    .catch(() => {
      // Unreachable owner endpoint leaves step 1 active so the walkthrough never blocks.
    })

  return guidedTourState
}

export function stopGuidedTour(): void {
  if (!guidedTourState.active) return
  startGeneration += 1
  guidedTourState.active = false
  tourMarker.active = false
  guidedTourState.collapsed = false
  const callback = onEndCallback
  onEndCallback = null
  if (callback) callback()
}

export function goToGuidedStep(index: number): void {
  if (!guidedTourState.active) return
  if (index >= GUIDED_STEPS.length) {
    stopGuidedTour()
    return
  }
  if (index < 0) return
  guidedTourState.stepIndex = index
}

export function nextGuidedStep(): void {
  goToGuidedStep(guidedTourState.stepIndex + 1)
}

export function prevGuidedStep(): void {
  const target = guidedTourState.stepIndex - 1
  // Skip step 0 when going back if an owner already existed before the tour started.
  if (target === 0 && guidedTourState.ownerExistedBefore) return
  goToGuidedStep(target)
}

export function toggleGuidedCollapsed(): void {
  guidedTourState.collapsed = !guidedTourState.collapsed
}

function toPositiveId(value: unknown): number {
  const id = Number(value)
  return Number.isFinite(id) && id > 0 ? id : 0
}

/** Reports that an owner was created (advances step 1 → step 2). */
export function notifyOwnerCreated(
  owner?: { id?: number | null; companyName?: string | null; firstName?: string | null; lastName?: string | null } | null
): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'setup-owner') return
  const label =
    (owner?.companyName || '').trim() ||
    [owner?.firstName, owner?.lastName].filter(Boolean).join(' ').trim()
  guidedTourState.createdOwner = { id: toPositiveId(owner?.id), name: label }
  goToGuidedStep(1)
}

/** Reports that a customer was created (advances step 2 → step 3). */
export function notifyCustomerCreated(customer?: (NamedCustomer & { id?: number | null }) | null): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'create-customer') return
  const label = customerDisplayName(customer)
  guidedTourState.createdCustomer = { id: toPositiveId(customer?.id), name: label }
  goToGuidedStep(2)
}

/** Reports that an article was saved in the catalog (advances step 3 → step 4). */
export function notifyArticleCreated(article?: { id?: number | null; name?: string | null } | null): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'create-article') return
  guidedTourState.createdArticle = {
    id: toPositiveId(article?.id),
    name: (article?.name || '').trim()
  }
  goToGuidedStep(3)
}

/** Reports that a service was saved in the catalog (advances step 4 → step 5). */
export function notifyServiceCreated(
  service?: { id?: number | null; name?: string | null; articleId?: number | null } | null
): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'create-service') return
  const linked = toPositiveId(service?.articleId)
  guidedTourState.createdService = {
    id: toPositiveId(service?.id),
    name: (service?.name || '').trim(),
    articleId: linked > 0 ? linked : null
  }
  goToGuidedStep(4)
}

/** Reports that a document was created (an offer advances step 5 → step 6). */
export function notifyDocumentCreated(
  doc?: { id?: number | null; documentTypeId?: number | null; invoiceNumber?: string | null } | null
): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'create-offer') return
  if (Number(doc?.documentTypeId) !== OFFER) return
  const id = toPositiveId(doc?.id)
  if (!id) return
  guidedTourState.createdOffer = {
    id,
    invoiceNumber: (doc?.invoiceNumber || '').trim()
  }
  goToGuidedStep(5)
}

/** Reports that an offer was converted into an invoice draft (advances step 6 → done). */
export function notifyDocumentConverted(result?: {
  targetId?: number | null
  targetType?: number | null
  invoiceNumber?: string | null
} | null): void {
  if (!guidedTourState.active) return
  if (currentGuidedStep().id !== 'convert-to-invoice') return
  if (Number(result?.targetType) !== INVOICE) return
  guidedTourState.convertedInvoice = {
    id: toPositiveId(result?.targetId),
    invoiceNumber: (result?.invoiceNumber || '').trim()
  }
  goToGuidedStep(6)
}

/**
 * Permanently removes the selected practice records from the database via `POST /api/tour/cleanup`
 * and notifies open views so their tables reload immediately.
 */
export async function cleanupGuidedTourData(
  selection: CleanupSelection,
  api: CleanupApiLike = tourService
): Promise<boolean> {
  if (guidedTourState.cleaningUp) return false
  guidedTourState.cleaningUp = true
  guidedTourState.cleanupError = null

  const payload = {
    invoiceId: selection.documents ? guidedTourState.convertedInvoice?.id ?? null : null,
    offerId: selection.documents ? guidedTourState.createdOffer?.id ?? null : null,
    serviceId: selection.service ? guidedTourState.createdService?.id ?? null : null,
    articleId: selection.article ? guidedTourState.createdArticle?.id ?? null : null,
    customerId: selection.customer ? guidedTourState.createdCustomer?.id ?? null : null,
    ownerId: selection.owner ? guidedTourState.createdOwner?.id ?? null : null
  }

  try {
    const result = await api.cleanup(payload)
    if (result.invoice) guidedTourState.convertedInvoice = null
    if (result.offer) guidedTourState.createdOffer = null
    if (result.service) guidedTourState.createdService = null
    if (result.article) guidedTourState.createdArticle = null
    if (result.customer) guidedTourState.createdCustomer = null
    if (result.owner) guidedTourState.createdOwner = null
    guidedTourState.cleanedUp = true
    if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent(TOUR_CLEANUP_EVENT, { detail: result }))
    }
    return true
  } catch (error) {
    const err = error as { response?: { data?: { message?: string } }, message?: string } | null
    guidedTourState.cleanupError = err?.response?.data?.message || err?.message || 'cleanup-failed'
    return false
  } finally {
    guidedTourState.cleaningUp = false
  }
}
