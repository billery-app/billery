<template>
  <button
    type="button"
    class="btn btn-small btn-outline"
    :data-testid="`snippet-${location}`"
    @mousedown.prevent
    @click="open"
  >
    {{ $t('snippets.insert') }}
  </button>
  <Teleport to="body">
    <dialog v-if="visible" ref="dialog" class="modal-panel" :aria-label="$t('snippets.insert')" @close="visible = false">
      <h2>{{ $t('snippets.insert') }}</h2>
      <SnippetList v-slot="{ item }" :location="location">
        <button type="button" class="choice" @click="pick(item.text)">
          <strong>{{ item.name }}</strong>
          <span>{{ preview(item.text) }}</span>
        </button>
      </SnippetList>
      <button type="button" class="btn btn-secondary" @click="dialog?.close()">{{ $t('common.close') }}</button>
    </dialog>
  </Teleport>
</template>

<script setup lang="ts">
import { inject, nextTick, ref, useTemplateRef } from 'vue'
import SnippetList from './SnippetList.vue'
import type { SnippetLocation } from '../../services/api/snippetService.ts'
import { SNIPPET_TEXT, insertText } from '../../utils/documents/snippetText.ts'

/** Document fields take resolved text. The mail editor keeps chips for resolution on send. */
const props = defineProps<{ location: SnippetLocation, field?: HTMLTextAreaElement | null }>()
const emit = defineEmits<{ insert: [text: string], remember: [] }>()
const resolve = inject(SNIPPET_TEXT, null)
const visible = ref(false)
const dialog = useTemplateRef('dialog')

/** Save the contenteditable range before focus moves into the dialog. */
async function open() {
  emit('remember')
  visible.value = true
  await nextTick()
  dialog.value?.showModal()
}

/** Preview exactly the text the user will copy, including the number of a draft. */
function preview(text: string) {
  return props.location === 'mail' ? text : resolve?.(text) ?? text
}

function pick(text: string) {
  dialog.value?.close()
  if (props.field) insertText(props.field, preview(text))
  else emit('insert', text)
}
</script>

<style scoped>
dialog { box-sizing: border-box; border: 0; color: var(--color-text); margin: auto; }
dialog::backdrop { background: var(--color-backdrop); }
.choice { display: grid; width: 100%; gap: 4px; background: transparent; padding: 8px; border: 0; text-align: left; color: inherit; font: inherit; cursor: pointer; }
.choice:hover, .choice:focus-visible { background: var(--color-primary-soft); }
.choice span { white-space: pre-wrap; overflow-wrap: anywhere; color: var(--color-text-muted); }
</style>
