import { computed, ref, shallowRef, watch } from 'vue'
import type { SearchResult } from '@/api/types.js'
import { t } from '@/i18n/index.js'
import searchService from '@/services/api/searchService.js'

/**
 * Search the catalog, customers and documents after typing pauses. Each change
 * invalidates both the timer and any request still in flight, as does unmounting.
 * A completed query with no hits is distinct from an empty field or an error.
 */
export function useSearch({ minLength, delay }: { minLength: number, delay: number }) {
  const query = ref('')
  const result = shallowRef<SearchResult>({})
  const loading = ref(false)
  const error = ref('')
  const lastQuery = ref('')
  const tooShort = computed(() => query.value.trim().length < minLength)
  const hasResults = computed(() => Object.values(result.value).some(rows => rows?.length))

  watch(query, (value, _previous, onCleanup) => {
    const term = value.trim()
    result.value = {}
    loading.value = false
    error.value = ''
    lastQuery.value = ''
    if (tooShort.value) return

    let active = true
    const timer = setTimeout(async () => {
      loading.value = true
      try {
        const { data } = await searchService.search(term)
        if (!active) return
        result.value = data
        lastQuery.value = term
      } catch (cause) {
        if (active) {
          const reason = cause instanceof Error ? cause.message : String(cause)
          error.value = t('search.failed', { reason })
        }
      } finally {
        if (active) loading.value = false
      }
    }, delay)

    onCleanup(() => {
      active = false
      clearTimeout(timer)
    })
  })

  return { query, result, loading, error, lastQuery, tooShort, hasResults }
}
