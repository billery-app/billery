<template>
  <div class="feedback" :class="{ open }" :data-testid="prefix">
    <button
      ref="toggle"
      type="button"
      class="feedback-toggle"
      :aria-expanded="open ? 'true' : 'false'"
      :aria-controls="panelId"
      :aria-label="$t('feedback.open')"
      :title="$t('feedback.open')"
      :data-testid="prefix + '-toggle'"
      @click="open ? close() : show()"
    >
      <svg viewBox="0 0 24 24" aria-hidden="true">
        <path d="M4 5h16v11H9l-5 4z" />
      </svg>
      <span class="feedback-toggle-label">{{ $t('feedback.label') }}</span>
    </button>

    <form
      v-show="open"
      :id="panelId"
      ref="panel"
      class="feedback-panel"
      role="dialog"
      :aria-label="title"
      :data-testid="panelId"
      @submit="$emit('submit', $event)"
      @keydown.esc="close"
    >
      <div class="feedback-head">
        <h2>{{ title }}</h2>
        <button type="button" class="feedback-close" :aria-label="$t('feedback.close')" @click="close">×</button>
      </div>

      <slot />
    </form>
  </div>
</template>

<script setup lang="ts">
import { nextTick, ref } from 'vue'

/** One feedback channel per shell. Keep its fields mounted so Escape preserves a draft. */
const props = defineProps<{ title: string, prefix: 'demo-feedback' | 'saas-feedback' }>()
defineEmits<{ submit: [event: Event] }>()
const panelId = props.prefix + '-panel'
const open = ref(false)
const toggle = ref<HTMLButtonElement>()
const panel = ref<HTMLFormElement>()

/** Focus the message only after v-show has made the form visible. */
async function show(): Promise<void> {
  open.value = true
  await nextTick()
  panel.value?.querySelector('textarea')?.focus()
}

/** Restore the keyboard position for both Escape and the close button. */
function close(): void {
  open.value = false
  toggle.value?.focus()
}
</script>

<style scoped>
.feedback {
  position: fixed;
  right: var(--space-4);
  bottom: var(--space-4);
  z-index: var(--z-sticky);
  display: flex;
  flex-direction: column-reverse;
  align-items: flex-end;
  gap: var(--space-2);
}
.feedback-toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: none;
  border-radius: var(--radius-round);
  background: var(--color-primary);
  color: var(--color-on-primary);
  cursor: pointer;
  box-shadow: var(--shadow-md);
  font: inherit;
}
.feedback-toggle:hover { background: var(--color-primary-hover); }
.feedback-toggle svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linejoin: round; }
.feedback-panel {
  max-height: calc(100dvh - 90px);
  overflow-y: auto;
  width: min(340px, calc(100vw - 2 * var(--space-4)));
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-surface);
  /* it sits inside the navigation, whose light text it would inherit */
  color: var(--color-text);
  box-shadow: var(--shadow-lg);
}
.feedback-head { display: flex; justify-content: space-between; align-items: center; }
.feedback-head h2 { margin: 0; font-size: 1.05rem; }
.feedback-close { border: none; background: none; font-size: 1.4rem; line-height: 1; cursor: pointer; color: var(--color-text-muted); }

/* phone: the button sits in the header, the form opens below it over the full width */
@media (max-width: 760px) {
  .feedback { position: static; margin-left: auto; }
  .feedback-toggle { background: transparent; color: var(--color-on-nav); box-shadow: none; padding: var(--space-2); }
  .feedback-toggle:hover { background: var(--color-nav-hover); }
  .feedback-toggle-label { display: none; }
  .feedback-panel {
    position: fixed;
    top: 60px;
    left: var(--space-2);
    right: var(--space-2);
    width: auto;
    z-index: var(--z-modal);
  }
}
</style>

<style>
/* the introductory tour has the screen: no button over its popovers */
body.driver-active .navbar .feedback { display: none; }
</style>
