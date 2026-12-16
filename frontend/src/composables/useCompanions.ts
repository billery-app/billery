import { computed, ref, watch } from 'vue'
import type { InjectionKey, Ref } from 'vue'
import articleAPI from '@/services/api/articleService.js'
import { collectDocumentItemKeys } from '@/utils/documents/itemSuggestions.ts'
import type { Companion, DocumentItemLike } from '@/utils/documents/itemSuggestions.ts'

/** How the document form hands the usual companions to every item row. */
export const COMPANIONS: InjectionKey<Ref<Companion[]>> = Symbol('companions')

/** The server answers for at most this many catalog items at once. */
const MAX_KEYS = 20

/**
 * The reminder of a forgotten line: for the catalog items on the document, what usually comes
 * along on the invoices ("normalerweise auch eine Anfahrt"). One request whenever the set of
 * catalog items changes; a late answer for an older set is dropped, and a failure leaves only the
 * fixed suggestions.
 */
export function useCompanions(items: Ref<readonly DocumentItemLike[]>): Ref<Companion[]> {
  const companions = ref<Companion[]>([])
  const keys = computed(() => [...collectDocumentItemKeys(items.value)].sort().slice(0, MAX_KEYS).join(','))
  let request = 0

  watch(keys, async joined => {
    const current = ++request
    if (!joined) {
      companions.value = []
      return
    }
    try {
      const response = await articleAPI.getCompanions(joined.split(','))
      if (current === request) companions.value = response.data
    } catch {
      if (current === request) companions.value = []
    }
  }, { immediate: true })

  return companions
}
