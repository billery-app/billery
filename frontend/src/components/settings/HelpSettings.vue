<template>
  <section class="settings-section" data-testid="help-settings">
    <div class="card help-card">
      <h3 class="help-heading">{{ $t('help.introHeading') }}</h3>
      <p class="muted">{{ $t('help.introText') }}</p>
      <div>
        <button type="button" class="btn btn-primary" data-testid="help-start-tour" @click="start">{{ $t('help.startIntro') }}</button>
      </div>
      <label v-if="canRepeat" class="checkbox-label">
        <input
          type="checkbox"
          data-testid="help-every-session"
          :checked="everySession"
          :disabled="!loaded || busy"
          @change="setEverySession(inputChecked($event))"
        />
        {{ $t('help.everySession') }}
      </label>
      <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
    </div>
    <div class="card help-card">
      <h3 class="help-heading">{{ $t('help.guidedHeading') }}</h3>
      <p class="muted">{{ $t('help.guidedText') }}</p>
      <div>
        <button type="button" class="btn btn-primary" data-testid="help-start-guided" @click="startGuided">{{ $t('help.startGuided') }}</button>
      </div>
    </div>
    <SaasFeedback v-if="saas" />
    <div v-if="showSupport" class="card help-card" data-testid="help-support">
      <h3 class="help-heading">{{ $t('help.supportHeading') }}</h3>
      <p class="muted">{{ desktop ? $t('help.supportTextDesktop', { version: supportVersion }) : $t('help.supportText') }}</p>
      <div>
        <a class="btn btn-secondary" :href="supportMail" data-testid="help-support-mail" @click="writeToSupport">{{ supportAddress }}</a>
      </div>
    </div>
    <div class="card help-card">
      <h3 class="help-heading">{{ $t('help.templatesHeading') }}</h3>
      <p class="muted">{{ $t('help.templatesText') }}</p>
      <div>
        <button type="button" class="btn btn-secondary" data-testid="help-start-template-tour" @click="startTemplates">{{ $t('help.startTemplates') }}</button>
      </div>
    </div>
    <HelpFaq />
    <AboutVersion />
  </section>
</template>

<script>
import { inputChecked } from '../../utils/dom.ts'
import tourService from '../../services/tour/tourService.js'
import { isSaas, session } from '../../services/platform/session.js'
import { runGuidedTour, runTemplateTour, runTour } from '../../utils/tour/tour.js'
import { isDesktopApp, openMail } from '../../services/platform/desktopApp.ts'
import AboutVersion from './help/AboutVersion.vue'
import HelpFaq from './help/HelpFaq.vue'
import SaasFeedback from './help/SaasFeedback.vue'

/** Where users of the desktop app write with questions and bugs (the only address it may open). */
export const SUPPORT_ADDRESS = 'support@billery.de'

/**
 * Einstellungen → App & Hilfe → Hilfe: starts the introductory tour or the templates tour and, in a self-hosted or desktop
 * installation, switches on "show it in every new browser session" (`/api/tour`). The demo shows
 * the tour in every session anyway, and SaaS keeps no tour state on the server.
 *
 * Below: the frequently asked questions with the links to the documentation ({@link HelpFaq})
 * and "Über diese Version" ({@link AboutVersion}: version, mode, licences; #18).
 *
 * Feedback & Support: in the desktop app a mail to {@link SUPPORT_ADDRESS}; in a self-hosted
 * installation to the address its operator set (`BILLERY_SUPPORT_EMAIL`, with version and mode in
 * the subject), none without one. SaaS has a separate form for the operator.
 * The demo keeps its own floating form.
 */
export default {
  name: 'HelpSettings',
  components: { AboutVersion, HelpFaq, SaasFeedback },
  data() {
    return {
      everySession: false,
      loaded: false,
      busy: false,
      error: null
    }
  },
  computed: {
    saas: isSaas,
    /** Only self-host and desktop store the setting (the installation's `user_settings`). */
    canRepeat() {
      return !isSaas() && !session.demo
    },
    /**
     * Desktop: always the project's address. Self-host: the operator's (`BILLERY_SUPPORT_EMAIL`),
     * none without it. Not in the demo (its feedback form goes to ntfy) and not in SaaS.
     */
    showSupport() {
      return !isSaas() && !session.demo && !!this.supportAddress
    },
    supportAddress() {
      return isDesktopApp() ? SUPPORT_ADDRESS : session.supportEmail
    },
    supportVersion() {
      return session.version || 'dev'
    },
    /**
     * The mail. In a browser with "Billery 0.4.0 (Self-Host)" as the subject, so a report says what
     * it is about. The desktop app may open exactly the bare address (its capability allows no
     * suffix, so a page could not add a hidden `bcc`); the text there asks for the version.
     */
    supportMail() {
      if (isDesktopApp()) return `mailto:${SUPPORT_ADDRESS}`
      const subject = `Billery ${session.version || 'dev'} (Self-Host)`
      return `mailto:${this.supportAddress}?subject=${encodeURIComponent(subject)}`
    },
    desktop() {
      return isDesktopApp()
    }
  },
  async mounted() {
    if (!this.canRepeat) return
    try {
      this.everySession = (await tourService.state()).everySession
      this.loaded = true
    } catch {
      this.error = this.$t('help.loadFailed')
    }
  },
  methods: {
    inputChecked,
    start() {
      runTour(this.$router)
    },
    startGuided() {
      runGuidedTour(this.$router)
    },
    startTemplates() {
      runTemplateTour(this.$router)
    },
    /** The desktop window does not follow a mailto link itself; the opener plugin does. */
    async writeToSupport(event) {
      if (isDesktopApp()) {
        event.preventDefault()
        await openMail(this.supportMail)
      }
    },
    async setEverySession(value) {
      this.busy = true
      this.error = null
      try {
        this.everySession = (await tourService.save({ everySession: value })).everySession
      } catch {
        this.error = this.$t('help.saveFailed')
      } finally {
        this.busy = false
      }
    }
  }
}
</script>

<style scoped>
.settings-section { display: flex; flex-direction: column; gap: var(--space-4); }
.help-card { display: flex; flex-direction: column; gap: var(--space-4); }
.help-heading { margin: 0; font-size: 1rem; color: var(--color-text); }
.muted { margin: 0; color: var(--color-text-muted); }
</style>
