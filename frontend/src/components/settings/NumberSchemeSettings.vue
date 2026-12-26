<template>
  <section class="settings-section" data-testid="number-prefix-settings">
    <div class="card prefix-card">
      <p class="muted">{{ $t('numbers.hint') }}</p>
      <p class="muted">{{ $t('numbers.patternHelp') }}</p>
      <p v-if="loadError" class="notice notice-error" role="alert">{{ loadError }}</p>
      <form v-else-if="rows.length" @submit.prevent="save">
        <div class="table-scroll" role="region" :aria-label="$t('settings.areas.numbers.title')" tabindex="0">
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('numbers.type') }}</th>
                <th>{{ $t('numbers.prefix') }}</th>
                <th>{{ $t('numbers.pattern') }}</th>
                <th>{{ $t('numbers.counter') }}</th>
                <th>{{ $t('numbers.nextSequence') }}</th>
                <th>{{ $t('numbers.next') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.documentTypeId">
                <td><label :for="`prefix-${row.documentTypeId}`">{{ typeLabel(row.documentTypeId) }}</label></td>
                <td>
                  <input
                    :id="`prefix-${row.documentTypeId}`"
                    v-model="draft[id(row)]!.prefix"
                    :disabled="!tenantWritable()"
                    class="form-control prefix-input"
                    maxlength="10"
                    autocomplete="off"
                    spellcheck="false"
                    :aria-invalid="!VALID_PREFIX.test(draft[id(row)]!.prefix.trim())"
                    :data-testid="`prefix-${row.documentTypeId}`"
                  />
                </td>
                <td>
                  <input
                    v-model="draft[id(row)]!.pattern"
                    :disabled="!tenantWritable()"
                    class="form-control pattern-input"
                    maxlength="40"
                    autocomplete="off"
                    spellcheck="false"
                    :aria-label="`${$t('numbers.pattern')} ${typeLabel(row.documentTypeId)}`"
                    :aria-invalid="!isValidPattern(draft[id(row)]!.pattern.trim())"
                    :data-testid="`pattern-${row.documentTypeId}`"
                  />
                </td>
                <td>
                  <select
                    v-model="draft[id(row)]!.yearly"
                    :disabled="!tenantWritable()"
                    class="form-control"
                    :aria-label="`${$t('numbers.counter')} ${typeLabel(row.documentTypeId)}`"
                    :data-testid="`yearly-${row.documentTypeId}`"
                  >
                    <option :value="true">{{ $t('numbers.yearly') }}</option>
                    <option :value="false">{{ $t('numbers.continuous') }}</option>
                  </select>
                </td>
                <td>
                  <input
                    v-model.number="draft[id(row)]!.next"
                    :disabled="!tenantWritable()"
                    type="number"
                    class="form-control next-input"
                    min="1"
                    step="1"
                    :aria-label="`${$t('numbers.nextSequence')} ${typeLabel(row.documentTypeId)}`"
                    :data-testid="`sequence-${row.documentTypeId}`"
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
          <button type="submit" class="btn btn-primary" :disabled="!tenantWritable() || busy || !changes.length || !!clientProblem" data-testid="prefix-save">
            {{ $t('common.save') }}
          </button>
        </div>
      </form>
    </div>
  </section>
</template>

<script setup lang="ts">
import { tenantWritable } from '../../services/platform/session.js'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import numberSchemes, { type SchemeChange, type TypeScheme } from '../../services/api/numberSchemeService.ts'
import { getDocumentTypeById } from '../../data/documentTypes.ts'
import { showToast } from '../../composables/useToast.ts'
import { localToday } from '../../utils/dates.ts'
import { formatNumber, isValidPattern, parsePattern } from '../../utils/documents/numberPattern.ts'

/**
 * Einstellungen → Dokumentvorlagen → Nummernkreise (#82): per document type the prefix ("RE" in RE-2026-007), the
 * structure of its numbers with placeholders, whether the counter starts again every year, and the
 * next counter, with a live preview of the next number (`utils/documents/numberPattern.ts`, like the
 * server). Numbers already given stay. The form checks what it can see (prefix format, a valid
 * structure, the year for a yearly counter, a next number that only goes up, the same prefix
 * twice); the server refuses everything else that could give a number twice. In SaaS only owners
 * and administrators see the area.
 */
const props = withDefaults(defineProps<{ api?: typeof numberSchemes }>(), { api: () => numberSchemes })

/** What the server accepts too (`NumberSchemeService`): 1 to 10 letters, digits, - and _. */
const VALID_PREFIX = /^[A-Za-z0-9_-]{1,10}$/

interface Draft { prefix: string, pattern: string, yearly: boolean, next: number }

const { t } = useI18n()
const rows = ref<TypeScheme[]>([])
const draft = reactive<Record<number, Draft>>({})
const busy = ref(false)
const error = ref('')
const loadError = ref('')

function id(row: TypeScheme): number {
  return row.documentTypeId ?? 0
}

function show(list: TypeScheme[]): void {
  rows.value = list
  for (const row of list) {
    draft[id(row)] = { prefix: row.prefix ?? '', pattern: row.pattern ?? '', yearly: row.yearly ?? true, next: row.nextSequence ?? 1 }
  }
}

onMounted(async () => {
  try {
    show(await props.api.list())
  } catch (err) {
    loadError.value = t('common.loadFailed', { reason: (err as Error).message })
  }
})

function typeLabel(typeId: number | undefined): string {
  return getDocumentTypeById(typeId ?? 0)?.label ?? String(typeId)
}

/** The next number as typed, or "…" while the structure is not valid. */
function preview(row: TypeScheme): string {
  const wanted = draft[id(row)]
  if (!wanted || !isValidPattern(wanted.pattern.trim())) return '…'
  return formatNumber(parsePattern(wanted.pattern.trim()), wanted.prefix.trim() || '…', localToday(), wanted.next || 1)
}

/** The types whose values differ from the stored ones, as the server takes them. */
const changes = computed<SchemeChange[]>(() =>
  rows.value.flatMap(row => {
    const wanted = draft[id(row)]
    if (!wanted) return []
    const change: SchemeChange = {
      documentTypeId: id(row),
      prefix: wanted.prefix.trim(),
      pattern: wanted.pattern.trim(),
      yearly: wanted.yearly,
      nextSequence: wanted.next
    }
    const same = change.prefix === row.prefix && change.pattern === row.pattern
      && change.yearly === row.yearly && change.nextSequence === row.nextSequence
    return same ? [] : [change]
  })
)

/** A problem the form can see before it asks the server. */
const clientProblem = computed(() => {
  const seen = new Set<string>()
  for (const row of rows.value) {
    const wanted = draft[id(row)]
    if (!wanted) continue
    const prefix = wanted.prefix.trim()
    if (!VALID_PREFIX.test(prefix)) return t('numbers.invalid', { prefix })
    if (seen.has(prefix.toLowerCase())) return t('numbers.duplicate', { prefix })
    seen.add(prefix.toLowerCase())
    if (!isValidPattern(wanted.pattern.trim())) return t('numbers.patternInvalid', { pattern: wanted.pattern.trim() })
    if (wanted.yearly && !parsePattern(wanted.pattern.trim()).hasYear) return t('numbers.yearlyNeedsYear', { type: typeLabel(row.documentTypeId) })
    if (!Number.isInteger(wanted.next) || wanted.next < (row.nextSequence ?? 1)) {
      return t('numbers.nextLower', { type: typeLabel(row.documentTypeId), min: row.nextSequence ?? 1 })
    }
  }
  return null
})

async function save(): Promise<void> {
  if (!changes.value.length || clientProblem.value) return
  busy.value = true
  error.value = ''
  try {
    show(await props.api.change(changes.value))
    showToast(t('numbers.saved'), { kind: 'success' })
  } catch (err) {
    error.value = (err as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.prefix-card { display: flex; flex-direction: column; gap: var(--space-4); }
.muted { margin: 0; color: var(--color-text-muted); }
.prefix-input { max-width: 7rem; font-family: var(--font-mono, monospace); text-transform: none; }
.pattern-input { min-width: 12rem; font-family: var(--font-mono, monospace); text-transform: none; }
.next-input { max-width: 7rem; }
.next-number { font-family: var(--font-mono, monospace); color: var(--color-text-strong); white-space: nowrap; }
.prefix-actions { display: flex; justify-content: flex-end; margin-top: var(--space-4); }
.notice { margin: var(--space-3) 0 0; }
.notice-error { color: var(--color-danger); }
</style>
