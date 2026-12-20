<template>
  <div class="card help-card" data-testid="help-about">
    <h3 class="help-heading">{{ $t('about.heading') }}</h3>
    <dl class="about-facts">
      <dt>{{ $t('about.version') }}</dt>
      <dd data-testid="about-version">{{ version }}</dd>
      <dt>{{ $t('about.mode') }}</dt>
      <dd data-testid="about-mode">{{ $t(`about.modes.${mode}`) }}</dd>
      <dt>{{ $t('about.license') }}</dt>
      <dd>
        <a :href="licenseUrl" target="_blank" rel="noopener noreferrer" @click="openInApp($event, licenseUrl)">{{ $t('about.licenseName') }}</a>
        · <a :href="PROJECT_URL" target="_blank" rel="noopener noreferrer" data-testid="about-source" @click="openInApp($event, `${PROJECT_URL}/`)">{{ $t('about.source') }}</a>
      </dd>
    </dl>
    <p class="muted">{{ $t('about.licenseText') }}</p>
    <div>
      <button
        type="button"
        class="btn btn-secondary"
        data-testid="about-show-licenses"
        :aria-expanded="showLicenses"
        @click="showLicenses = !showLicenses"
      >{{ showLicenses ? $t('about.hideLicenses') : $t('about.showLicenses') }}</button>
    </div>
    <ThirdPartyLicenses v-if="showLicenses" />
  </div>
</template>

<script>
import { isSaas, session } from '../../../services/platform/session.js'
import { isDesktopApp, openProjectPage, PROJECT_URL } from '../../../services/platform/desktopApp.ts'
import ThirdPartyLicenses from './ThirdPartyLicenses.vue'

/**
 * Einstellungen → App & Hilfe → Hilfe → "Über diese Version" (#18): the version of the backend (`GET
 * /api/config`, from the build: `BILLERY_APP_VERSION`), how Billery runs here, its own licence
 * with the link to the source code (AGPL: also for whoever uses a hosted instance), and on request
 * the third-party components with their licences.
 */
export default {
  name: 'AboutVersion',
  components: { ThirdPartyLicenses },
  data() {
    return { showLicenses: false, PROJECT_URL }
  },
  computed: {
    version() {
      return session.version || 'dev'
    },
    /** @returns {'desktop'|'saas'|'demo'|'selfhost'} */
    mode() {
      if (isDesktopApp()) return 'desktop'
      if (isSaas()) return 'saas'
      return session.demo ? 'demo' : 'selfhost'
    },
    licenseUrl() {
      return `${PROJECT_URL}/blob/main/LICENSE`
    }
  },
  methods: {
    /** The desktop window opens no link that leaves the app; the opener plugin does. */
    async openInApp(event, url) {
      if (isDesktopApp()) {
        event.preventDefault()
        await openProjectPage(url)
      }
    }
  }
}
</script>

<style scoped>
.help-card { display: flex; flex-direction: column; gap: var(--space-4); }
.help-heading { margin: 0; font-size: 1rem; color: var(--color-text); }
.muted { margin: 0; color: var(--color-text-muted); }
.about-facts { display: grid; grid-template-columns: max-content 1fr; gap: var(--space-2) var(--space-4); margin: 0; }
.about-facts dt { color: var(--color-text-muted); }
.about-facts dd { margin: 0; }
</style>
