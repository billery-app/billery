import { ref } from 'vue'
import type { CustomerSummaryDto, InvoiceDto, InvoicePageDto } from '@/api/types.js'
import customerAPI from '@/services/api/customerService.js'

/** The tabs of the customer card. */
export type CardTab = 'invoices' | 'offers' | 'costCalculations'

/** A tab's name in `GET /api/customers/{id}/documents`. */
const API_TAB: Record<CardTab, 'invoices' | 'offers' | 'calculations'> = {
  invoices: 'invoices',
  offers: 'offers',
  costCalculations: 'calculations'
}

/** Documents per page of a tab; "Weitere laden" fetches the next one. */
export const CARD_PAGE_SIZE = 20

/** What a tab shows: the pages loaded so far; `page` is -1 before the first one. */
export interface TabPage {
  items: InvoiceDto[]
  total: number
  page: number
}

function emptyPages(): Record<CardTab, TabPage> {
  return {
    invoices: { items: [], total: 0, page: -1 },
    offers: { items: [], total: 0, page: -1 },
    costCalculations: { items: [], total: 0, page: -1 }
  }
}

/**
 * The documents and figures of a customer card (Prüfbericht F7): the figures are summed by the
 * server, each tab comes a page at a time and is loaded when it is first opened, so the card never
 * loads every document of the customer. The caller drops answers for a customer it has left.
 */
export function useCustomerDocuments() {
  const summary = ref<CustomerSummaryDto | null>(null)
  const pages = ref<Record<CardTab, TabPage>>(emptyPages())

  /** One page of a tab of a customer, from the server. */
  async function fetchPage(customerId: number, tab: CardTab, page: number): Promise<InvoicePageDto> {
    return (await customerAPI.getDocuments(customerId, API_TAB[tab], page, CARD_PAGE_SIZE)).data
  }

  /** The figures and the first page of the open tab, together. */
  async function fetchCard(customerId: number, tab: CardTab) {
    const [figures, first] = await Promise.all([customerAPI.getSummary(customerId), fetchPage(customerId, tab, 0)])
    return { summary: figures.data, first }
  }

  /** Forgets everything shown, e.g. when another customer is opened. */
  function clearCard(figures: CustomerSummaryDto | null = null): void {
    summary.value = figures
    pages.value = emptyPages()
  }

  /** Shows a loaded page: page 0 replaces the tab's rows, a later page is appended. */
  function showPage(tab: CardTab, data: InvoicePageDto): InvoiceDto[] {
    const page = data.page ?? 0
    const items = page === 0 ? data.items ?? [] : [...pages.value[tab].items, ...data.items ?? []]
    pages.value[tab] = { items, total: data.total ?? 0, page }
    return items
  }

  /** Whether the tab has rows the server has not sent yet. */
  function hasMoreIn(tab: CardTab): boolean {
    const page = pages.value[tab]
    return page.page >= 0 && page.items.length < page.total
  }

  return { summary, pages, fetchPage, fetchCard, clearCard, showPage, hasMoreIn }
}
