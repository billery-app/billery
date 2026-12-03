<template>
  <section class="settings-section" data-testid="number-prefix-settings">
    <div class="card prefix-card">
      <p class="muted">{{ $t('numbers.hint') }}</p>
      <p v-if="loadError" class="notice notice-error" role="alert">{{ loadError }}</p>
      <form v-else-if="rows.length" @submit.prevent="save">
        <div class="table-scroll" role="region" :aria-label="$t('settings.areas.numbers.title')" tabindex="0">
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('numbers.type') }}</th>
                <th>{{ $t('numbers.prefix') }}</th>
                <th>{{ $t('numbers.next') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.documentTypeId">
                <td><label :for="`prefix-${row.documentTypeId}`">{{ typeLabel(row.documentTypeId) }}</label></td>
                <td>
                  <input
                    :id="`prefix-${row.documentTypeId}`"
                    v-model="draft[row.documentTypeId]"
                    class="form-control prefix-input"
                    maxlength="10"
                    autocomplete="off"
                    spellcheck="false"
                    :aria-invalid="!valid(draft[row.documentTypeId])"
                    :data-testid="`prefix-${row.documentTypeId}`"
                  />
                </td>
                <td class="next-number" :data-testid="`next-${row.documentTypeId}`">{{ preview(row) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-if="clientProblem" class="notice notice-error" role="alert">{{ clientProblem }}</p>
        <p v-if="error" class="notice notice-error" role="alert" data-testid="prefix-error">{{ error }}</p>
        <div class="prefix-actions">
          <button type="submit" class="btn btn-primary" :disabled="busy || !changed || !!clientProblem" data-testid="prefix-save">
            {{ $t('common.save') }}
          </button>
        </div>
      </form>
    </div>
  </section>
</template>

<script>
import numberPrefixService from '../services/numberPrefixService.js'
import { getDocumentTypeById } from '../data/documentTypes.ts'
import { showToast } from '../composables/useToast.ts'

/** What the server accepts too (`NumberPrefixService`): 1 to 10 letters, digits, - and _. */
const VALID = /^[A-Za-z0-9_-]{1,10}$/

/**
 * Einstellungen → Nummernkreise (#82, step 1): the prefix of every document type ("RE" in
 * RE-2026-007) with a live preview of the next number. Numbers already given stay; the counter of
 * each type and year continues. The server refuses a prefix two types would share or that another
 * type's documents already carry, because a number must never be given twice (GoBD); the form
 * checks format and doubles before it sends. In SaaS only owners and administrators see the area.
 */
export default {
  name: 'NumberPrefixSettings',
  props: {
    /** The service (tests replace it). */
    api: { type: Object, default: () => numberPrefixService }
  },
  data() {
    return {
      /** @type {import('@/api/types.js').TypePrefix[]} */
      rows: [],
      /** @type {Record<number, string>} */
      draft: {},
      busy: false,
      error: null,
      loadError: null
    }
  },
  computed: {
    /** The prefixes that differ from the stored ones, trimmed. */
    changes() {
      /** @type {Record<number, string>} */
      const changes = {}
      for (const row of this.rows) {
        const value = (this.draft[row.documentTypeId] || '').trim()
        if (value !== row.prefix) changes[row.documentTypeId] = value
      }
      return changes
    },
    changed() {
      return Object.keys(this.changes).length > 0
    },
    /** A problem the form can see before it asks the server: format or the same prefix twice. */
    clientProblem() {
      const values = this.rows.map(row => (this.draft[row.documentTypeId] || '').trim())
      const invalid = values.find(value => !VALID.test(value))
      if (invalid !== undefined) return this.$t('numbers.invalid', { prefix: invalid })
      const seen = new Set()
      for (const value of values) {
        const key = value.toLowerCase()
        if (seen.has(key)) return this.$t('numbers.duplicate', { prefix: value })
        seen.add(key)
      }
      return null
    }
  },
  async mounted() {
    try {
      this.show(await this.api.list())
    } catch (err) {
      this.loadError = this.$t('common.loadFailed', { reason: err.message })
    }
  },
  methods: {
    /** @param {import('@/api/types.js').TypePrefix[]} rows */
    show(rows) {
      this.rows = rows
      this.draft = Object.fromEntries(rows.map(row => [row.documentTypeId, row.prefix]))
    },
    /** @param {number} id */
    typeLabel(id) {
      return getDocumentTypeById(id)?.label ?? String(id)
    },
    /** @param {string} value */
    valid(value) {
      return VALID.test((value || '').trim())
    },
    /**
     * The next number with the prefix as typed.
     * @param {import('@/api/types.js').TypePrefix} row
     */
    preview(row) {
      const prefix = (this.draft[row.documentTypeId] || '').trim() || '…'
      return `${prefix}-${row.year}-${String(row.nextSequence).padStart(3, '0')}`
    },
    async save() {
      if (!this.changed || this.clientProblem) return
      this.busy = true
      this.error = null
      try {
        this.show(await this.api.change(this.changes))
        showToast(this.$t('numbers.saved'), { kind: 'success' })
      } catch (err) {
        this.error = err.message
      } finally {
        this.busy = false
      }
    }
  }
}
</script>

<style scoped>
.prefix-card { display: flex; flex-direction: column; gap: var(--space-4); }
.muted { margin: 0; color: var(--color-text-muted); }
.prefix-input { max-width: 9rem; font-family: var(--font-mono, monospace); text-transform: none; }
.next-number { font-family: var(--font-mono, monospace); color: var(--color-text-strong); white-space: nowrap; }
.prefix-actions { display: flex; justify-content: flex-end; margin-top: var(--space-4); }
.notice { margin: var(--space-3) 0 0; }
.notice-error { color: var(--color-danger); }
</style>
