<template>
  <div
    ref="root"
    class="unsaved-changes-dialog"
    tabindex="-1"
    @click.self="emit('resolve', 'cancel')"
    @keydown.esc.stop="emit('resolve', 'cancel')"
  >
    <div class="dialog-content" role="dialog" aria-modal="true" aria-labelledby="unsaved-changes-title">
      <h3 id="unsaved-changes-title">{{ $t('editor.unsavedTitle') }}</h3>
      <p>{{ $t('editor.unsavedText') }}</p>
      <div class="dialog-actions">
        <button type="button" class="btn btn-secondary" @click="emit('resolve', 'cancel')">{{ $t('common.cancel') }}</button>
        <button type="button" class="btn btn-danger" @click="emit('resolve', 'discard')">{{ $t('editor.discard') }}</button>
        <button type="button" class="btn btn-primary" :disabled="!canSave" @click="emit('resolve', 'save')">{{ $t('common.save') }}</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import type { CloseAction } from '../../composables/useUnsavedChangesGuard.ts'

/**
 * Asks what happens to unsaved template changes when the editor closes (out of `TemplateEditor`,
 * #84): "Abbrechen" keeps editing (also backdrop and Esc), "Verwerfen" closes without saving,
 * "Speichern" saves first and is off while the template cannot be saved. The editor shows it while
 * its `useUnsavedChangesGuard` asks; the focus moves into it so Esc and Tab work at once.
 */
defineProps<{
  /** Whether the template may be saved (name, blocks, no errors). */
  canSave: boolean
}>()

const emit = defineEmits<{
  /** The user's choice, for `guard.resolve`. */
  resolve: [action: CloseAction]
}>()

const root = ref<HTMLElement | null>(null)

onMounted(() => root.value?.focus())
</script>

<style scoped>
.unsaved-changes-dialog {
  position: fixed;
  inset: 0;
  background: var(--color-backdrop-dark);
  display: flex;
  justify-content: center;
  align-items: center;
  z-index: 1100;
  outline: none;
}

.dialog-content {
  background: var(--color-surface);
  border-radius: 8px;
  box-shadow: var(--shadow-xl);
  padding: 24px;
  max-width: 440px;
  width: 90%;
}

h3 {
  margin: 0 0 12px;
  font-size: 1.15rem;
}

p {
  margin: 0 0 20px;
  color: var(--color-text-strong);
  line-height: 1.5;
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.btn {
  padding: 8px 16px;
  white-space: nowrap;
}

@media (max-width: 600px) {
  .dialog-content {
    padding: 18px;
  }

  .dialog-actions {
    flex-wrap: wrap;
  }

  .dialog-actions button {
    flex: 1 1 auto;
  }
}
</style>
