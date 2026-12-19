<template>
  <div class="settings-view">
    <template v-if="!selected || !mobile">
      <h1>{{ $t('settings.title') }}</h1>
      <div ref="grid" class="settings-grid">
        <router-link
          v-for="group in groups"
          :key="group.id"
          :to="'/settings/group/' + group.id"
          class="settings-card"
          :data-group="group.id"
          :aria-haspopup="mobile ? undefined : 'dialog'"
          :data-testid="'settings-group-' + group.id"
        >
          <span class="card-icon"><img :src="group.icon" alt="" /></span>
          <span class="copy">
            <strong>{{ group.title }}</strong>
            <span class="description">{{ group.description }}</span>
          </span>
          <span class="chevron" aria-hidden="true">›</span>
        </router-link>
      </div>
      <p v-if="session.version" class="app-version" data-testid="app-version">
        {{ $t('settings.version', { version: session.version }) }}
      </p>
    </template>

    <component
      :is="mobile ? 'section' : 'dialog'"
      v-if="selected"
      ref="menu"
      class="settings-menu"
      aria-labelledby="menu-title"
      data-testid="settings-menu"
      @cancel.prevent="close"
      @click.self="!mobile && close()"
    >
      <div class="menu-content">
        <router-link v-if="mobile" v-slot="{ href }" to="/settings" custom>
          <a :href="href" class="back-link" data-testid="settings-back" @click.prevent="close">{{ $t('settings.back') }}</a>
        </router-link>
        <header>
          <img :src="selected.icon" alt="" />
          <component :is="mobile ? 'h1' : 'h2'" id="menu-title">{{ selected.title }}</component>
          <button v-if="!mobile" type="button" @click="close">{{ $t('common.close') }}</button>
        </header>
        <div class="menu-list">
          <router-link
            v-for="area in selected.areas"
            :key="area.id"
            :to="area.to"
            :data-testid="'settings-card-' + area.id"
            class="menu-item"
          >
            <span class="copy">
              <span class="item-title">{{ area.title }}</span>
              <span class="description">{{ area.description }}</span>
            </span>
            <span class="chevron" aria-hidden="true">›</span>
          </router-link>
          <div v-for="label in selected.planned" :key="label" class="menu-item planned">
            {{ label }} <span>{{ $t('settings.planned') }}</span>
          </div>
        </div>
      </div>
    </component>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { visibleGroups } from '../utils/settingsAreas.js'
import { session } from '../services/platform/session.js'

/** One URL per group keeps Back and rotation working across both layouts. */
const route = useRoute()
const router = useRouter()
const groups = computed(visibleGroups)
const selected = computed(() => groups.value.find(group => group.id === route.meta.group))
const viewport = window.matchMedia?.('(max-width: 760px)')
const mobile = ref(viewport?.matches ?? false)
const menu = useTemplateRef<HTMLElement>('menu')
const grid = useTemplateRef<HTMLElement>('grid')

function resize() {
  mobile.value = viewport.matches
}
viewport?.addEventListener('change', resize)
onBeforeUnmount(() => viewport?.removeEventListener('change', resize))

/** The native dialog traps focus, makes the overview inert and supports Escape. */
watch(menu, element => {
  if (element instanceof HTMLDialogElement) element.showModal()
  else if (element) {
    element.querySelector<HTMLElement>('.back-link')?.focus({ preventScroll: true })
    window.scrollTo(0, 0)
  }
}, { flush: 'post' })

/** Restore keyboard focus on Escape, browser Back and the mobile back link. */
watch(selected, (current, previous) => {
  if (previous && !current) {
    grid.value?.querySelector<HTMLElement>(`[data-group="${previous.id}"]`)?.focus()
  }
}, { flush: 'post' })

/** A bookmarked menu may have no overview in browser history. */
function close() {
  if (router.options.history.state.back === '/settings') router.back()
  else void router.replace('/settings')
}
</script>

<style scoped>
.settings-view {
  max-width: 1400px;
  margin: 0 auto;
  padding: 32px 20px;
  color: var(--color-text-strong);
}
h1, h2 { color: var(--color-heading); font-size: 26px; line-height: 32px; }
.settings-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  grid-auto-rows: 1fr;
  gap: 16px;
  margin-top: 24px;
}
.settings-card, .menu-item {
  display: flex;
  align-items: center;
  gap: 14px;
  color: inherit;
  text-decoration: none;
  overflow-wrap: anywhere;
}
.settings-card {
  min-height: 94px;
  padding: 12px 17px;
  background: var(--color-surface);
  border: 1px solid var(--color-panel-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
}
.settings-card:hover { border-color: var(--color-primary); box-shadow: var(--shadow-md); }
.card-icon {
  display: grid;
  place-items: center;
  flex: 0 0 44px;
  height: 44px;
  border-radius: 10px;
  background: var(--color-panel-header);
}
.copy { display: grid; flex: 1; min-width: 0; gap: 3px; line-height: 20px; }
.description { font-size: 13.6px; line-height: 18px; color: var(--color-secondary-text); }
.chevron { color: var(--color-chevron); font-size: 24px; font-weight: bold; line-height: 28px; }
.app-version { text-align: center; margin-top: 24px; font-size: 12px; color: var(--color-secondary-text); }

dialog {
  margin: auto;
  width: 443px;
  max-height: 90dvh;
  background: var(--color-surface);
  color: inherit;
  border: 1px solid var(--color-panel-border);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-xl);
}
dialog::backdrop { background: var(--color-backdrop); }
header { display: flex; align-items: center; gap: 12px; padding: 14px 22px; background: var(--color-panel-header); }
header img { width: 26px; height: 26px; }
h2 { flex: 1; font-size: 17px; line-height: 22px; }
button, .back-link { color: var(--color-primary); font-weight: 500; }
button { min-height: 36px; border: 0; font-family: inherit; font-size: 14px; cursor: pointer; background: none; }
button:hover { text-decoration: underline; }
.menu-item { padding: 14px 22px; gap: 12px; border-top: 1px solid var(--color-panel-border); }
.menu-item .copy { gap: 2px; }
.menu-item:focus-visible { outline-offset: -2px; }
.item-title { font-weight: var(--font-weight-medium); }
a.menu-item:hover, a.menu-item:focus-visible { background: var(--color-primary-soft); }
.planned { color: var(--color-secondary-text); justify-content: space-between; font-size: 15px; padding-block: 10px; }
.planned span { background: var(--color-surface-muted); border-radius: 6px; padding: 4px 9px; font-size: 12px; }

@media (max-width: 1020px) {
  .settings-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 760px) {
  .settings-view { padding: 18px 12px; }
  h1 { font-size: 22px; line-height: 28px; }
  .settings-grid { grid-template-columns: minmax(0, 1fr); gap: 12px; margin-top: 16px; }
  .settings-card { padding: 6px 14px; }
  .app-version { margin-top: 16px; }
  .settings-menu { display: block; margin-top: -12px; }
  header h1 { min-width: 0; overflow-wrap: anywhere; }
  .back-link { display: inline-flex; align-items: center; min-height: 44px; margin: 0; padding: 0 12px 0 2px; font-size: 16px; }
  header { gap: 10px; padding: 6px 2px 18px; background: transparent; }
  .menu-list { border: 1px solid var(--color-panel-border); border-radius: var(--radius-lg); }
  .menu-item { padding: 16px; }
  .menu-item:first-child { border-top: none; }
}
@media (max-width: 760px) and (prefers-reduced-motion: no-preference) {
  .settings-menu { animation: enter-page 220ms ease-out; }
  @keyframes enter-page { from { transform: translateX(24px); opacity: 0; } }
}
</style>
