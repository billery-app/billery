<template>
  <section class="settings-section card" data-testid="snippet-settings">
    <p class="muted">{{ $t('snippets.hint') }}</p>
    <form v-if="draft" @submit.prevent="save">
      <label for="snippet-name">{{ $t('common.columns.name') }}</label>
      <input id="snippet-name" v-model="draft.name" class="form-control" maxlength="120" required />
      <span>{{ $t('snippets.text') }}</span>
      <VariableTextInput v-model="draft.text" :label="$t('snippets.text')" multiline />
      <fieldset>
        <legend>{{ $t('snippets.locations') }}</legend>
        <label v-for="field in locations" :key="field">
          <input v-model="draft[field]" type="checkbox" />
          {{ $t(`snippets.${field}`) }}
        </label>
      </fieldset>
      <div class="actions">
        <button class="btn btn-primary" :disabled="busy">{{ $t('common.save') }}</button>
        <button type="button" class="btn btn-secondary" :disabled="busy" @click="draft = null">{{ $t('common.cancel') }}</button>
      </div>
    </form>
    <button v-else-if="canWrite" type="button" class="btn btn-primary" :disabled="busy" @click="edit()">{{ $t('snippets.add') }}</button>
    <SnippetList ref="list" v-slot="{ item }">
      <strong>{{ item.name }}</strong>
      <div class="muted">{{ labels(item) }}</div>
      <p class="body">{{ item.text }}</p>
      <div v-if="canWrite && !draft" class="actions">
        <button type="button" class="btn btn-small btn-secondary" :disabled="busy" @click="edit(item)">{{ $t('common.edit') }}</button>
        <button type="button" class="btn btn-small btn-danger" :disabled="busy" @click="remove(item)">{{ $t('common.delete') }}</button>
      </div>
    </SnippetList>
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef } from 'vue'
import { useI18n } from 'vue-i18n'
import VariableTextInput from '../editor/VariableTextInput.vue'
import SnippetList from '../snippets/SnippetList.vue'
import snippets, { locations, type Snippet, type SnippetInput } from '../../services/api/snippetService.ts'
import { tenantWritable } from '../../services/platform/session.js'
import { canWrite as mayWrite } from '../../utils/roles.ts'
import { askConfirm } from '../../composables/useConfirm.ts'
import { showToast } from '../../composables/useToast.ts'
import { unknownVariablesIn } from '../../utils/template/variableText.js'

const { t } = useI18n()
const list = useTemplateRef('list')
const canWrite = computed(() => tenantWritable() && mayWrite())
const draft = ref<SnippetInput | null>(null)
const busy = ref(false)

/** Show the same field names as the checkboxes. */
function labels(item: Snippet) {
  return locations.filter(field => item[field]).map(field => t(`snippets.${field}`)).join(' · ')
}

/** Keep the list unchanged until the edited copy has been accepted. */
async function edit(item?: Snippet) {
  draft.value = item ? { ...item } : {
    name: '', text: '', documentNotes: false, lineDescription: false, freeText: false, mail: false
  }
  await nextTick()
  document.getElementById('snippet-name')?.focus()
}

/** Warn about typos locally. The API validates every write including direct calls. */
async function save() {
  const item = draft.value
  if (!item || busy.value) return
  const unknown = unknownVariablesIn(item.text)
  if (unknown.length) {
    showToast(t('snippets.unknown', { names: unknown.join(', ') }), { kind: 'error' })
    return
  }
  if (!item.name.trim() || !item.text.trim() || !locations.some(field => item[field])) {
    showToast(t('errors.request.snippetInvalid'), { kind: 'error' })
    return
  }
  busy.value = true
  try {
    await snippets.save(item)
    draft.value = null
    await list.value?.load()
    showToast(t('snippets.saved'), { kind: 'success' })
  } catch (e) {
    showToast(e instanceof Error ? e.message : t('common.failed'), { kind: 'error' })
  } finally {
    busy.value = false
  }
}

/** Removing a source leaves existing copies untouched. */
async function remove(item: Snippet) {
  if (!await askConfirm(t('snippets.confirm', { name: item.name }))) return
  busy.value = true
  try {
    await snippets.remove(item.id)
    await list.value?.load()
  } catch (e) {
    showToast(e instanceof Error ? e.message : t('common.failed'), { kind: 'error' })
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.card { max-width: 760px; }
form { display: grid; gap: 10px; }
.actions, fieldset { display: flex; gap: 12px; flex-wrap: wrap; }
fieldset { border: 1px solid var(--color-border); border-radius: 6px; min-width: 0; }
.body { white-space: pre-wrap; }
</style>
