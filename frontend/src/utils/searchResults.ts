import type { RouteLocationRaw } from 'vue-router'
import type { SearchResult } from '@/api/types.js'
import { formatNumber } from './format.ts'

/** Document groups in display order. A result always opens in the viewer on its own tab. */
const DOCUMENT_GROUPS = [
  { key: 'invoices', tab: 'invoice', prefix: 'RE', icon: '📄', label: 'dashboard.invoice' },
  { key: 'offers', tab: 'offer', prefix: 'AN', icon: '💼', label: 'search.offer' },
  { key: 'calculations', tab: 'costCalculation', prefix: 'KV', icon: '📊', label: 'search.calculation' }
] as const

/** The price displayed in the table and in the compact result list. */
export function searchPrice(value: number | undefined): string {
  return `${formatNumber(value, { minimumFractionDigits: 2 })} €`
}

/** Both searches use the same fallback for unnumbered drafts and the same view link. */
export function documentGroups(result: SearchResult, limit?: number) {
  return DOCUMENT_GROUPS.map(group => ({
    ...group,
    rows: (result[group.key] ?? []).slice(0, limit).map(doc => ({
      ...doc,
      number: doc.documentNumber || `${group.prefix}-${doc.id}`,
      target: { path: '/invoices', query: { view: doc.id, type: group.tab } }
    }))
  })).filter(group => group.rows.length)
}

/** The same target is used for a click and for Enter on a highlighted hit. */
export interface SpotlightItem {
  name?: string
  detail?: string
  target: RouteLocationRaw
}

interface SpotlightGroup {
  title: string
  icon: string
  items: SpotlightItem[]
}

/** Limit each group once, before rendering and keyboard navigation. */
export function spotlightGroups(result: SearchResult): SpotlightGroup[] {
  const limit = 5
  return [
    {
      title: 'nav.customers',
      icon: '👤',
      items: (result.customers ?? []).slice(0, limit).map(customer => ({
        name: customer.displayName,
        detail: customer.email,
        target: `/customers/${customer.id}`
      }))
    },
    {
      title: 'catalog.articles',
      icon: '📦',
      items: (result.articles ?? []).slice(0, limit).map(article => ({
        name: article.name,
        detail: searchPrice(article.salesValue),
        target: `/articles-services?article=${article.id}`
      }))
    },
    {
      title: 'catalog.services',
      icon: '🔧',
      items: (result.services ?? []).slice(0, limit).map(service => ({
        name: service.name,
        detail: `${searchPrice(service.price)} / ${service.unit ?? ''}`,
        target: `/articles-services?service=${service.id}`
      }))
    },
    {
      title: 'catalog.packages.title',
      icon: '🧰',
      items: (result.packages ?? []).slice(0, limit).map(pkg => ({
        name: pkg.name,
        detail: pkg.description ?? '',
        target: `/articles-services?package=${pkg.id}`
      }))
    },
    ...documentGroups(result, limit).map(group => ({
      title: `search.kinds.${group.key}`,
      icon: group.icon,
      items: group.rows.map(doc => ({
        name: doc.number,
        detail: `${doc.customerName ?? ''} - ${searchPrice(doc.totalPrice)}`,
        target: doc.target
      }))
    }))
  ].filter(group => group.items.length)
}
