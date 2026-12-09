<template>
  <div v-if="actions.length" ref="root" class="action-menu">
    <button
      ref="button"
      type="button"
      class="btn btn-secondary"
      aria-haspopup="menu"
      :aria-controls="menuId"
      :aria-expanded="open ? 'true' : 'false'"
      @click="toggle"
      @keydown.down.prevent="show"
      @keydown.up.prevent="show"
    >{{ label }} <span class="action-menu-caret" aria-hidden="true">▾</span></button>
    <ul
      v-if="open"
      :id="menuId"
      ref="list"
      class="action-menu-list"
      role="menu"
      :aria-label="menuLabel"
      @keydown="onKeydown"
    >
      <li v-for="action in actions" :key="action.key" role="none">
        <button
          type="button"
          role="menuitem"
          :class="['action-menu-item', { 'action-menu-item-danger': action.danger }]"
          :disabled="disabled"
          @click="choose(action)"
        >{{ action.label }}</button>
      </li>
    </ul>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'

/**
 * A button that opens a menu of further actions, as the "Mehr" menu of the document view (out of
 * `DocumentViewModal`, #84). It follows the menu-button pattern of WAI-ARIA: the arrow keys open
 * it and move through its entries, Home and End jump, Escape closes it (and only it, not a dialog
 * around it) and returns the focus to the button, Tab closes it and moves on, a click elsewhere
 * closes it. The list opens upwards, for a bar at the bottom of a dialog.
 */

/** One entry: what it says, whether it destroys something (red), and what it does. */
export interface MenuAction {
  key: string
  label: string
  danger?: boolean
  run: () => unknown
}

defineProps<{
  /** The entries; without any, nothing is shown. */
  actions: MenuAction[]
  /** The button's text ("Mehr"). */
  label: string
  /** The menu's accessible name ("Weitere Aktionen"). */
  menuLabel: string
  /** Disables every entry, for instance while an action is under way. */
  disabled?: boolean
}>()

const menuId = useId()
const open = ref(false)
const root = ref<HTMLElement | null>(null)
const button = ref<HTMLButtonElement | null>(null)
const list = ref<HTMLUListElement | null>(null)

/** The entries of the open menu that can take the focus. */
function items(): HTMLButtonElement[] {
  return list.value
    ? [...list.value.querySelectorAll<HTMLButtonElement>('[role="menuitem"]:not(:disabled)')]
    : []
}

/** Opens the menu and puts the focus on its first entry. */
async function show(): Promise<void> {
  open.value = true
  await nextTick()
  items()[0]?.focus()
}

/**
 * Closes the menu.
 * @param returnFocus put the focus back on the button (keyboard use)
 */
function close(returnFocus = false): void {
  open.value = false
  if (returnFocus) button.value?.focus()
}

function toggle(): void {
  if (open.value) close()
  else void show()
}

/** Keyboard use of the open menu (see the component's description). */
function onKeydown(event: KeyboardEvent): void {
  const entries = items()
  const index = entries.indexOf(document.activeElement as HTMLButtonElement)
  const focus = (i: number): void => {
    event.preventDefault()
    entries[(i + entries.length) % entries.length]?.focus()
  }
  if (event.key === 'ArrowDown') focus(index + 1)
  else if (event.key === 'ArrowUp') focus(index - 1)
  else if (event.key === 'Home') focus(0)
  else if (event.key === 'End') focus(entries.length - 1)
  else if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    close(true)
  } else if (event.key === 'Tab') {
    close()
  }
}

/** Runs an entry; the menu closes first so a confirmation it asks is not covered. */
function choose(action: MenuAction): void {
  close()
  action.run()
}

function onDocumentClick(event: MouseEvent): void {
  if (root.value && !root.value.contains(event.target as Node)) {
    open.value = false
  }
}

/** While the menu is open, a click anywhere else closes it. */
watch(open, (isOpen) => {
  if (isOpen) document.addEventListener('click', onDocumentClick, true)
  else document.removeEventListener('click', onDocumentClick, true)
})

onBeforeUnmount(() => document.removeEventListener('click', onDocumentClick, true))

// the dialog closes the menu when it shows another document
defineExpose({ close })
</script>

<style scoped>
.action-menu {
  position: relative;
}

.action-menu-caret {
  font-size: 0.8em;
}

/* Opens upwards: such a bar is the last thing in its dialog. */
.action-menu-list {
  position: absolute;
  right: 0;
  bottom: calc(100% + var(--space-1));
  z-index: 2;
  min-width: 200px;
  margin: 0;
  padding: var(--space-1) 0;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-surface);
  box-shadow: var(--shadow-lg);
  list-style: none;
}

.action-menu-item {
  display: block;
  width: 100%;
  padding: 10px var(--space-4);
  border: 0;
  background: none;
  color: var(--color-text);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.action-menu-item:hover:not(:disabled),
.action-menu-item:focus-visible {
  background: var(--color-surface-muted);
  outline: none;
}

.action-menu-item:focus-visible {
  box-shadow: inset 0 0 0 2px var(--color-focus-ring);
}

.action-menu-item:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.action-menu-item-danger {
  color: var(--color-danger);
}

.action-menu-item-danger:hover:not(:disabled),
.action-menu-item-danger:focus-visible {
  background: var(--color-danger-soft);
}

@media (max-width: 600px) {
  .action-menu { display: flex; flex: 1 1 auto; }
  /* the bar's own buttons share its rows the same way */
  .action-menu > .btn { flex: 1 1 auto; min-height: 40px; }
  .action-menu-list { right: auto; left: 0; }
  .action-menu-item { min-height: 44px; }
}
</style>
