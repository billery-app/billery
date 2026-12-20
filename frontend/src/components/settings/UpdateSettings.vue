<template>
  <section class="settings-section" data-testid="update-settings">
    <div class="card update-card">
      <p class="update-version">
        {{ $t('updates.installed') }} <strong data-testid="update-current">{{ state ? state.current : '…' }}</strong>
      </p>

      <p v-if="loadFailed" class="update-notice update-notice--error" role="alert">{{ $t('updates.readFailed') }}</p>

      <template v-else-if="state">
        <!-- the check cannot run here: say why, nothing else -->
        <p v-if="!state.configurable" class="muted" data-testid="update-off">
          {{ state.current === 'dev' ? $t('updates.devBuild') : $t('updates.offByOperator') }}
        </p>

        <template v-else-if="state.enabled">
          <p v-if="state.failed" class="update-notice" data-testid="update-failed">{{ $t('updates.failed') }}</p>
          <div v-else-if="state.available" class="update-notice update-notice--new" data-testid="update-available">
            <p class="update-headline">{{ $t('updates.available', { version: state.latest }) }}</p>
            <p>
              <a :href="state.releaseUrl" target="_blank" rel="noopener noreferrer" data-testid="update-release-notes" @click="openInApp($event, state.releaseUrl)">{{ $t('updates.releaseNotes') }}</a>
            </p>
            <template v-if="installable">
              <p class="muted">{{ $t('updates.desktopHint') }}</p>
              <button
                type="button"
                class="btn btn-primary"
                :disabled="installing"
                data-testid="update-install"
                @click="install"
              >{{ $t('updates.install') }}</button>
              <p v-if="step" class="update-step" role="status" data-testid="update-step">{{ step }}</p>
              <p v-if="installError" class="update-notice update-notice--error" role="alert" data-testid="update-error">
                {{ installError }}
              </p>
            </template>
            <p v-else-if="desktop" class="muted">{{ $t('updates.desktopManual') }}</p>
            <p v-else class="muted">
              {{ $t('updates.selfhostHint') }}
              <a :href="SELFHOST_GUIDE" target="_blank" rel="noopener noreferrer">{{ $t('updates.selfhostGuide') }}</a>
            </p>
          </div>
          <p v-else class="update-notice update-notice--ok" data-testid="update-current-ok">
            {{ $t('updates.upToDate') }}
          </p>
          <p v-if="state.checkedAt" class="muted small">{{ $t('updates.checkedAt', { time: formatTime(state.checkedAt) }) }}</p>
          <button type="button" class="btn btn-secondary btn-small" :disabled="busy" data-testid="update-refresh" @click="refresh">
            {{ $t('updates.checkNow') }}
          </button>
        </template>

        <label v-if="state.configurable" class="update-toggle">
          <input type="checkbox" :checked="state.enabled" :disabled="busy" data-testid="update-enabled" @change="toggle(inputChecked($event))" />
          {{ $t('updates.toggle') }}
        </label>
        <p v-if="state.configurable" class="muted small">{{ $t('updates.privacy') }}</p>
      </template>
    </div>
  </section>
</template>

<script>
import { formatDateTime } from '../../utils/format.ts'
import updateService from '../../services/platform/updateService.js'
import backupService from '../../services/api/backupService.js'
import { canInstallUpdates, installUpdate, isDesktopApp, openProjectPage } from '../../services/platform/desktopApp.ts'
import { session, setAvailableUpdate } from '../../services/platform/session.js'

/** The update procedure for Docker installations (backup, pull, start, check). */
const SELFHOST_GUIDE = 'https://github.com/billery-app/billery/blob/main/docs/operations/updating.md'

/**
 * Einstellungen → App & Hilfe → Updates (#54, self-host and desktop): the installed version, whether a newer
 * release exists, and the switch for the check (`services/platform/updateService.js`).
 *
 * The desktop app installs an update itself: first a backup ("Jetzt sichern"; without one nothing
 * is installed), then the signed installer from the newest release (`installUpdate`). Windows
 * then restarts the app in the new version, Linux uses it from the next start. A self-hosted
 * installation links to its update procedure instead (the operator pulls the new image).
 */
export default {
  name: 'UpdateSettings',
  props: {
    /** The update service (tests replace it). */
    api: { type: Object, default: () => updateService },
    /** The backup service (tests replace it). */
    backups: { type: Object, default: () => backupService },
    /** Installs the update (tests replace it). */
    installer: { type: Function, default: installUpdate }
  },
  data() {
    return {
      SELFHOST_GUIDE,
      state: null,
      loadFailed: false,
      busy: false,
      installing: false,
      step: '',
      installError: ''
    }
  },
  computed: {
    desktop() {
      return session.desktop || isDesktopApp()
    },
    installable() {
      return canInstallUpdates()
    }
  },
  async mounted() {
    try {
      this.state = await this.api.get()
      setAvailableUpdate(this.state)
    } catch {
      this.loadFailed = true
    }
  },
  methods: {
    /** The release notes are on GitHub; the desktop window opens them through the opener plugin. */
    async openInApp(event, url) {
      if (isDesktopApp()) {
        event.preventDefault()
        await openProjectPage(url)
      }
    },
    /** @param {Event} event */
    inputChecked(event) {
      return /** @type {HTMLInputElement} */ (event.target).checked
    },
    /** @param {string} iso */
    formatTime(iso) {
      return formatDateTime(iso, 'medium')
    },
    async refresh() {
      this.busy = true
      try {
        this.state = await this.api.get(true)
        setAvailableUpdate(this.state)
      } catch {
        this.loadFailed = true
      } finally {
        this.busy = false
      }
    },
    /** @param {boolean} enabled */
    async toggle(enabled) {
      this.busy = true
      try {
        this.state = await this.api.setEnabled(enabled)
        setAvailableUpdate(this.state)
      } catch {
        this.loadFailed = true
      } finally {
        this.busy = false
      }
    },
    /** Backup first, then download and install the signed update. */
    async install() {
      this.installing = true
      this.installError = ''
      try {
        this.step = this.$t('updates.stepBackup')
        try {
          await this.backups.backupNow()
        } catch {
          this.step = ''
          this.installError = this.$t('updates.backupFailed')
          return
        }
        this.step = this.$t('updates.stepDownload')
        const result = await this.installer(share => {
          this.step = share === null
            ? this.$t('updates.stepDownload')
            : this.$t('updates.stepDownloadShare', { percent: Math.round(share * 100) })
        })
        this.step = result === 'installed' ? this.$t('updates.stepDone') : this.$t('updates.stepNothing')
      } catch (error) {
        this.step = ''
        const text = String(error?.message ?? error)
        // the updater has no entry for this kind of installation (a self-built MSI, …)
        this.installError = /`platforms` object/.test(text)
          ? this.$t('updates.notForThisInstallation')
          : this.$t('updates.installFailed', { reason: text })
      } finally {
        this.installing = false
      }
    }
  }
}
</script>

<style scoped>
.update-card { display: flex; flex-direction: column; gap: var(--space-3); align-items: flex-start; }
.update-version { margin: 0; }
.muted { margin: 0; color: var(--color-text-muted); }
.small { font-size: 0.9em; }
.update-notice {
  margin: 0;
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  border: 1px solid var(--color-border);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  align-items: flex-start;
  align-self: stretch;
}
.update-notice p { margin: 0; }
.update-notice--new { border-color: var(--color-primary-border); background: var(--color-primary-soft); }
.update-notice--ok { color: var(--color-success-hover); }
.update-notice--error { color: var(--color-danger); border-color: var(--color-danger); }
.update-headline { font-weight: 600; }
.update-step { margin: 0; }
.update-toggle { display: flex; align-items: center; gap: var(--space-2); cursor: pointer; }
</style>
