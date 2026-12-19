<template>
  <div class="settings-view settings-area-view">
    <SettingsGroupHeader :area-id="activeAreaId" />
    <component :is="areaComponent" v-if="areaComponent" v-bind="areaProps" />
  </div>
</template>

<script>
import { findArea } from '../utils/settingsAreas.js'
import SettingsGroupHeader from '../components/settings/SettingsGroupHeader.vue'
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
 * A sub-page of the settings: the group header with tabs (when the group has several areas) and
 * the component for the route's `meta.area`. Whether the area may be opened at all is decided
 * before, by the router guard (`guardSettingsArea`).
 */
export default {
  name: 'SettingsAreaView',
  components: { SettingsGroupHeader },
  computed: {
    mailSection() {
      const tab = this.$route.query.tab
      if (tab === 'templates' || this.$route.hash === '#mail-templates') return 'templates'
      return 'accounts'
    },
    exportSection() {
      const tab = this.$route.query.tab
      const hash = this.$route.hash
      if ((tab === 'company-export' || hash === '#company-export') && findArea('companyExport')?.available()) {
        return 'company-export'
      }
      if ((tab === 'company-import' || hash === '#company-import') && findArea('companyImport')?.available()) {
        return 'company-import'
      }
      return 'gobd'
    },
    /** Which tab id is highlighted in {@link SettingsGroupHeader}. */
    activeAreaId() {
      const area = /** @type {string} */ (this.$route.meta.area)
      if (area === 'mail' && this.mailSection === 'templates') return 'mailTemplates'
      if (area === 'export' && this.exportSection === 'company-export') return 'companyExport'
      if (area === 'export' && this.exportSection === 'company-import') return 'companyImport'
      return area
    },
    /** Props forwarded to the active settings component. */
    areaProps() {
      const area = this.$route.meta.area
      if (area === 'recurring') return { create: this.$route.query.create === '1' }
      if (area === 'mail') return { section: this.mailSection }
      if (area === 'export') return { section: this.exportSection }
      return {}
    },
    /** The component that shows the area's settings. */
    areaComponent() {
      return COMPONENTS[this.$route.meta.area] || null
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

@media (max-width: 760px) {
  .settings-view { padding: 12px; }
}
</style>
