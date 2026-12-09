<template>
  <div class="toast-host" data-testid="toast-host">
    <div
      v-for="toast in toasts"
      :key="toast.id"
      :class="['toast', `toast-${toast.kind}`]"
      :role="toast.kind === 'error' ? 'alert' : 'status'"
      data-testid="toast"
      @mouseenter="holdToast(toast.id)"
      @mouseleave="releaseToast(toast.id)"
      @focusin="holdToast(toast.id)"
      @focusout="releaseToast(toast.id)"
    >
      <span class="toast-message">{{ toast.message }}</span>
      <button
        v-if="toast.action"
        type="button"
        class="toast-action"
        data-testid="toast-action"
        @click="runToastAction(toast.id)"
      >{{ toast.action.label }}</button>
      <button type="button" class="toast-close" :aria-label="$t('common.close')" @click="dismissToast(toast.id)">×</button>
    </div>
  </div>
</template>

<script setup>
import { dismissToast, holdToast, releaseToast, runToastAction, toasts } from '../../composables/useToast.ts'
</script>

<style scoped>
.toast-host {
  position: fixed;
  bottom: var(--space-6);
  left: 50%;
  z-index: var(--z-toast);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  width: min(32rem, calc(100% - 2 * var(--space-4)));
  transform: translateX(-50%);
  pointer-events: none;
}
.toast {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  background: var(--color-nav);
  color: var(--color-on-nav);
  box-shadow: var(--shadow-lg);
  pointer-events: auto;
}
.toast-error { background: var(--color-danger); }
.toast-message { flex: 1; }
.toast-action,
.toast-close {
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  cursor: pointer;
}
.toast-action { font-weight: 600; text-decoration: underline; }
.toast-close { font-size: 1.25em; line-height: 1; opacity: 0.8; }
/* above the bottom navigation of the phone layout (App.vue) */
@media (max-width: 760px) {
  .toast-host { bottom: calc(76px + env(safe-area-inset-bottom, 0px)); }
}
</style>
