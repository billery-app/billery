<template>
  <header class="settings-group-header">
    <div :class="['top-bar', { 'has-tabs': tabs.length > 1 }]">
      <router-link to="/settings" class="back-link" data-testid="settings-back">
        {{ $t('settings.back') }}
      </router-link>

      <nav
        v-if="tabs.length > 1"
        class="settings-tabs"
        data-testid="settings-tabs"
        :aria-label="heading"
      >
        <router-link
          v-for="tab in tabs"
          :key="tab.id"
          :to="tab.to"
          :data-testid="'settings-tab-' + tab.id"
          :class="['tab-btn', { active: tab.id === areaId }]"
          :aria-current="tab.id === areaId ? 'page' : undefined"
        >
          {{ tab.title }}
        </router-link>
      </nav>
    </div>

    <label v-if="tabs.length > 1" class="mobile-settings-picker" for="mobile-settings-tab">
      <span>{{ $t('settings.section') }}</span>
      <select
        id="mobile-settings-tab"
        data-testid="mobile-settings-tab"
        :value="areaId"
        @change="selectTab(inputValue($event))"
      >
        <option v-for="tab in tabs" :key="tab.id" :value="tab.id">{{ tab.title }}</option>
      </select>
    </label>

    <div class="header-top">
      <div class="header-copy">
        <div class="title-row">
          <img v-if="group" :src="group.icon" alt="" class="group-icon" />
          <h1>{{ heading }}</h1>
        </div>
        <p v-if="activeDescription" class="area-description" data-testid="settings-area-description">
          {{ activeDescription }}
        </p>
      </div>
      <div v-if="$slots.actions" class="header-actions">
        <slot name="actions" />
      </div>
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { t } from '../../i18n/index.js'
import { inputValue } from '../../utils/dom.ts'
import { findArea, groupForArea } from '../../utils/settingsAreas.js'

/**
 * Shared header for settings sub-pages: back link, top-centered pill tab bar on desktop (matching
 * Documents and Catalog), group title with optional page actions, and a native select on mobile.
 */
const props = defineProps<{
  areaId: string
  fallbackTitle?: string
}>()

const router = useRouter()
const group = computed(() => groupForArea(props.areaId))
const tabs = computed(() => group.value?.areas ?? [])
const heading = computed(() => group.value?.title ?? findArea(props.areaId)?.title ?? props.fallbackTitle ?? t('settings.title'))
const activeDescription = computed(() =>
  tabs.value.find(tab => tab.id === props.areaId)?.description ?? findArea(props.areaId)?.description ?? ''
)

function selectTab(id: string) {
  const target = tabs.value.find(tab => tab.id === id)
  if (target) void router?.push(target.to)
}
</script>

<style scoped>
.settings-group-header {
  margin-bottom: 24px;
}

.top-bar {
  margin-bottom: 6px;
}

.top-bar.has-tabs {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
  gap: 16px;
  margin-bottom: 24px;
}

.top-bar.has-tabs .back-link {
  justify-self: start;
  margin-bottom: 0;
  white-space: nowrap;
}

.settings-tabs {
  display: flex;
  justify-content: center;
  gap: 0;
  padding: 4px;
  border-radius: 12px;
  background: var(--color-surface-muted);
  max-width: 100%;
}

.settings-tabs .tab-btn {
  display: inline-flex;
  align-items: center;
  padding: 12px 28px;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: var(--color-text-muted);
  text-decoration: none;
  font-size: 15px;
  font-weight: 600;
  line-height: 1.2;
  transition: all 0.2s;
  white-space: nowrap;
}

.settings-tabs .tab-btn:hover {
  color: var(--color-text-strong);
  background: color-mix(in srgb, var(--color-surface) 50%, transparent);
}

.settings-tabs .tab-btn.active {
  background: var(--color-surface);
  color: var(--color-primary);
  box-shadow: var(--shadow-md);
}

.header-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}

.header-copy {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.title-row {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.area-description {
  margin: 0;
  color: var(--color-text-muted);
  font-size: 0.95rem;
}

.group-icon {
  width: 30px;
  height: 30px;
  flex: 0 0 auto;
}

h1 {
  margin: 0;
  font-size: 1.75rem;
  color: var(--color-heading);
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}

.mobile-settings-picker {
  display: none;
}

@media (max-width: 1100px) {
  .top-bar.has-tabs {
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 12px;
  }

  .settings-tabs {
    align-self: center;
    flex-wrap: wrap;
  }

  .settings-tabs .tab-btn {
    padding: 10px 20px;
  }
}

@media (max-width: 760px) {
  .settings-group-header {
    margin-bottom: 18px;
  }

  .top-bar.has-tabs {
    margin-bottom: 10px;
    gap: 0;
  }

  .header-top {
    flex-direction: column;
    align-items: stretch;
    gap: 12px;
  }

  .header-actions {
    flex-direction: column;
    align-items: stretch;
    gap: 12px;
  }

  h1 {
    font-size: 1.45rem;
  }

  .settings-tabs {
    display: none;
  }

  .mobile-settings-picker {
    display: flex;
    flex-direction: column;
    gap: 6px;
    width: 100%;
    min-width: 0;
    margin: 0 0 14px;
    color: var(--color-text-strong);
    font-size: 14px;
    font-weight: 600;
  }

  .mobile-settings-picker select {
    box-sizing: border-box;
    width: 100%;
    max-width: 100%;
    min-width: 0;
    min-height: 44px;
    padding: 9px 12px;
    border: 1px solid var(--color-border-strong);
    border-radius: 6px;
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 16px;
  }
}
</style>
