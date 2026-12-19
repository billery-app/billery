<template>
  <div class="settings-view">
    <h1>{{ $t('settings.title') }}</h1>
    <div class="settings-grid">
      <router-link
        v-for="group in groups"
        :key="group.id"
        :to="group.to"
        class="settings-card"
        :data-group="group.id"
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
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { visibleGroups } from '../utils/settingsAreas.js'
import { session } from '../services/platform/session.js'

/** Each overview card opens its group's sub-page directly (tabbed when it has multiple areas). */
const groups = computed(visibleGroups)
</script>

<style scoped>
.settings-view {
  flex: 1;
  display: flex;
  flex-direction: column;
  max-width: 1400px;
  margin: 0 auto;
  padding: 32px 20px;
  color: var(--color-text-strong);
}
h1 { color: var(--color-heading); font-size: 26px; line-height: 32px; }
.settings-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  grid-auto-rows: 1fr;
  gap: 20px;
  margin-top: 28px;
}
.settings-card {
  display: flex;
  align-items: center;
  gap: 16px;
  min-height: 116px;
  padding: 20px 22px;
  color: inherit;
  text-decoration: none;
  overflow-wrap: anywhere;
  background: var(--color-surface);
  border: 1px solid var(--color-panel-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
}
.settings-card:hover { border-color: var(--color-primary); box-shadow: var(--shadow-md); }
.settings-card strong { font-size: 18px; line-height: 24px; }
.card-icon {
  display: grid;
  place-items: center;
  flex: 0 0 56px;
  height: 56px;
  border-radius: 12px;
  background: var(--color-panel-header);
}
.card-icon img { width: 38px; height: 38px; }
.copy { display: grid; flex: 1; min-width: 0; gap: 4px; line-height: 22px; }
.description { font-size: 15px; line-height: 20px; color: var(--color-secondary-text); }
.chevron { color: var(--color-chevron); font-size: 26px; font-weight: bold; line-height: 28px; }
.app-version { text-align: right; margin-top: auto; padding-top: 32px; font-size: var(--font-size-xs); color: var(--color-secondary-text); }

@media (max-width: 1020px) {
  .settings-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 760px) {
  .settings-view { padding: 18px 12px; }
  h1 { font-size: 22px; line-height: 28px; }
  .settings-grid { grid-template-columns: minmax(0, 1fr); gap: 12px; margin-top: 16px; }
  .settings-card { min-height: 94px; padding: 6px 14px; gap: 14px; }
  .settings-card strong { font-size: 16px; line-height: 20px; }
  .card-icon { flex: 0 0 44px; height: 44px; border-radius: 10px; }
  .card-icon img { width: 31px; height: 31px; }
  .copy { gap: 3px; line-height: 20px; }
  .description { font-size: 13.6px; line-height: 18px; }
  .chevron { font-size: 24px; }
  .app-version { padding-top: 20px; }
}
</style>
