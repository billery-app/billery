<template>
  <div
    v-if="question"
    class="modal-backdrop confirm-backdrop"
    data-testid="confirm-dialog"
    @click.self="answerConfirm(false)"
    @keydown.esc.prevent.stop="answerConfirm(false)"
  >
    <div class="modal-panel modal-panel-sm" role="alertdialog" aria-modal="true" :aria-describedby="messageId">
      <p :id="messageId" class="confirm-message">{{ question.message }}</p>
      <div class="confirm-buttons">
        <button type="button" class="btn btn-secondary" data-testid="confirm-cancel" @click="answerConfirm(false)">
          {{ $t('common.cancel') }}
        </button>
        <button
          ref="agree"
          type="button"
          :class="['btn', question.danger ? 'btn-danger' : 'btn-primary']"
          data-testid="confirm-ok"
          @click="answerConfirm(true)"
        >{{ question.confirmLabel || $t('common.ok') }}</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { answerConfirm, confirmState } from '../../composables/useConfirm.ts'

const question = computed(() => confirmState.open)
/** @type {import('vue').Ref<HTMLButtonElement | null>} */
const agree = ref(null)
const messageId = 'confirm-message'
/** @type {HTMLElement | null} */
let previousFocus = null

onMounted(() => {
  confirmState.hosted = true
})
onBeforeUnmount(() => {
  confirmState.hosted = false
  answerConfirm(false)
})

// The agreeing button takes the focus (Enter answers, Escape cancels); afterwards the focus goes back.
watch(question, async (open, before) => {
  if (open && !before) {
    previousFocus = /** @type {HTMLElement | null} */ (document.activeElement)
    await nextTick()
    agree.value?.focus()
  } else if (!open && before) {
    previousFocus?.focus?.()
    previousFocus = null
  }
})
</script>

<style scoped>
.confirm-backdrop { z-index: var(--z-toast); }
.confirm-message { margin: 0 0 var(--space-6); white-space: pre-line; }
.confirm-buttons { display: flex; justify-content: flex-end; gap: var(--space-3); flex-wrap: wrap; }
</style>
