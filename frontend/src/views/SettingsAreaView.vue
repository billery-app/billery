<template>
  <div class="settings-view settings-area-view">
    <header class="view-header">
      <router-link to="/settings" class="back-link" data-testid="settings-back">{{ $t('settings.back') }}</router-link>
      <!-- visible: a sub-page is not a navigation destination of its own (unlike the overview) -->
      <h1>{{ area ? area.title : $t('settings.title') }}</h1>
    </header>
    <component :is="areaComponent" v-if="areaComponent" v-bind="areaProps" />
  </div>
</template>

<script>
import { findArea } from '../utils/settingsAreas.js'
import AccountSettings from '../components/settings/AccountSettings.vue'
import BackupSettings from '../components/settings/BackupSettings.vue'
import ExportSettings from '../components/settings/ExportSettings.vue'
import HelpSettings from '../components/settings/HelpSettings.vue'
import LanguageSettings from '../components/settings/LanguageSettings.vue'
import LegalSettings from '../components/settings/LegalSettings.vue'
import MailSettings from '../components/settings/MailSettings.vue'
import DunningSettings from '../components/settings/DunningSettings.vue'
import NumberSchemeSettings from '../components/settings/NumberSchemeSettings.vue'
import RecurringSettings from '../components/settings/RecurringSettings.vue'
import SnippetSettings from '../components/settings/SnippetSettings.vue'
import TeamSettings from '../components/settings/TeamSettings.vue'
import UpdateSettings from '../components/settings/UpdateSettings.vue'

/** Which component an area's sub-page shows (`/settings/<id>`). */
const COMPONENTS = {
  account: AccountSettings,
  team: TeamSettings,
  snippets: SnippetSettings,
  numbers: NumberSchemeSettings,
  recurring: RecurringSettings,
  export: ExportSettings,
  backup: BackupSettings,
  mail: MailSettings,
  reminders: DunningSettings,
  language: LanguageSettings,
  updates: UpdateSettings,
  legal: LegalSettings,
  help: HelpSettings
}

/**
 * A sub-page of the settings: the area named by the route's `meta.area`, under its title, with a
 * way back to the overview. Whether the area may be opened at all is decided before, by the
 * router guard (`guardSettingsArea`).
 */
export default {
  name: 'SettingsAreaView',
  computed: {
    /** Open the same plan editor as the create button, respecting its role check. */
    areaProps() {
      return this.$route.meta.area === 'recurring' ? { create: this.$route.query.create === '1' } : {}
    },
    /** The area of the current route (title, description). */
    area() {
      return findArea(/** @type {string} */ (this.$route.meta.area))
    },
    /** The component that shows the area's settings. */
    areaComponent() {
      return COMPONENTS[this.$route.meta.area] || null
    }
  },
  mounted() {
    // Target only named sections of this view, never an arbitrary fragment in the shell.
    const hash = this.$route.hash
    if (['#company-import', '#company-export', '#mail-templates'].includes(hash)) {
      this.$el.querySelector(hash)?.focus()
    }
  }
}
</script>

<style scoped>
.settings-view {
  padding: 20px;
  max-width: 1400px;
  margin: 0 auto;
}

.view-header {
  margin-bottom: 24px;
}

.view-header h1 {
  margin: 0;
  font-size: 1.75rem;
  color: var(--color-text);
}

@media (max-width: 600px) {
  .settings-view { padding: 12px; }
}
</style>
