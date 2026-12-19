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
    <div v-if="versionLabel" class="app-version" data-testid="app-version">
      <router-link
        v-if="updateLabel"
        to="/settings/updates"
        class="version-link"
        :title="updateLabel"
        :aria-label="`${versionLabel} – ${updateLabel}`"
        data-testid="app-version-update"
      >
        <span>{{ versionLabel }}</span>
        <span class="update-dot" aria-hidden="true">!</span>
      </router-link>
      <span v-else>{{ versionLabel }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { t } from '../i18n/index.js'
import { visibleGroups } from '../utils/settingsAreas.js'
import { isSaas, session } from '../services/platform/session.js'

/** Prefixes numeric release numbers with `v` while keeping `dev` or already-prefixed values as-is. */
function formatVersion(version: string) {
  return /^\d/.test(version) ? `v${version}` : version
}

/** Each overview card opens its group's sub-page directly (tabbed when it has multiple areas). */
const groups = computed(visibleGroups)
const versionLabel = computed(() => (session.version ? formatVersion(session.version) : ''))
const updateLabel = computed(() =>
  !isSaas() && !session.demo && session.availableUpdate
    ? t('settings.updateAvailable', { version: formatVersion(session.availableUpdate) })
    : ''
)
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
.app-version {
  display: flex;
  justify-content: flex-end;
  margin-top: auto;
  padding-top: 32px;
  font-size: var(--font-size-xs);
  color: var(--color-secondary-text);
}
.version-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: inherit;
  text-decoration: none;
}
.version-link:hover { color: var(--color-primary); text-decoration: underline; }
.update-dot {
  display: inline-grid;
  place-items: center;
  width: 15px;
  height: 15px;
  border-radius: var(--radius-round);
  background: var(--color-warning-soft);
  border: 1px solid var(--color-warning-border);
  color: var(--color-warning-text);
  font-size: 10px;
  font-weight: var(--font-weight-bold);
  line-height: 1;
}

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
