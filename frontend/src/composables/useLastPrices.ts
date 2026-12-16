import { computed, ref, watch } from 'vue'
import type { InjectionKey, Ref } from 'vue'
import customerAPI from '@/services/api/customerService.js'
import { collectDocumentItemKeys } from '@/utils/documents/itemSuggestions.ts'
import type { DocumentItemLike } from '@/utils/documents/itemSuggestions.ts'

/** The newest earlier line of a catalog item for this customer, as the server sends it. */
export interface LastPrice {
  documentNumber?: string
  documentDate?: string
  unitPrice?: number
}

/** Catalog key (`service:7`) → the newest line the customer was offered or billed. */
export type LastPrices = Ref<Map<string, LastPrice>>

/** How the document form hands its last prices to every item row (`provide` / `inject`). */
export const LAST_PRICES: InjectionKey<LastPrices> = Symbol('lastPrices')

/**
 * The price history of the document form: for the chosen customer and the catalog items on the
 * document, what the customer was charged last time ("zuletzt 65,00 €"). One request whenever the
 * customer or the set of catalog items changes; an answer for a customer left meanwhile is
 * dropped. Without customer or catalog items there is nothing to ask.
 */
export function useLastPrices(customerId: Ref<unknown>, items: Ref<readonly DocumentItemLike[]>): LastPrices {
  const prices = ref(new Map<string, LastPrice>())
  const keys = computed(() => [...collectDocumentItemKeys(items.value)].sort().join(','))
  let request = 0

  watch([() => Number(customerId.value) || 0, keys], async ([id, joined]) => {
    const current = ++request
    if (!id || !joined) {
      prices.value = new Map()
      return
    }
    try {
      const response = await customerAPI.getLastPrices(id, joined.split(','))
      if (current !== request) return
      prices.value = new Map(response.data.map(line => [`${line.itemType}:${line.itemId}`, line]))
    } catch {
      // the history is a hint; without it the form works as before
      if (current === request) prices.value = new Map()
    }
  }, { immediate: true })

  return prices
}
