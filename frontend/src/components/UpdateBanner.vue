<template>
  <div v-if="version" class="update-banner" role="status" data-testid="update-banner">
    <span>{{ $t('updates.banner', { version }) }}</span>
    <router-link to="/settings/updates" class="btn btn-secondary btn-small" @click="dismiss">{{ $t('updates.bannerDetails') }}</router-link>
    <button type="button" class="btn btn-small btn-outline" data-testid="update-banner-dismiss" @click="dismiss">
      {{ $t('updates.bannerDismiss') }}
    </button>
  </div>
</template>

<script>
import updateService from '../services/updateService.js'
import { isSaas, session } from '../services/session.js'

/** `localStorage`: the version whose notice was dismissed, so it does not come back for it. */
export const DISMISSED = 'billery.update.dismissed'

/**
 * A narrow notice under the navigation when a newer release exists (#54, self-host and desktop):
 * "Billery x.y.z ist verfügbar", a link to Einstellungen → Updates and "Ausblenden". Dismissed per
 * version in this browser; the next release shows it again. Asks the backend once when the app
 * starts (which asks GitHub at most every 12 hours, and not at all when the check is off). Never
 * in SaaS or the demo.
 */
export default {
  name: 'UpdateBanner',
  props: {
    /** The update service (tests replace it). */
    api: { type: Object, default: () => updateService },
    /** The browser storage (tests replace it). */
    storage: {
      type: /** @type {import('vue').PropType<Pick<Storage, 'getItem' | 'setItem'> | null>} */ (Object),
      default: () => browserStorage()
    }
  },
  data() {
    return { version: '' }
  },
  async mounted() {
    if (isSaas() || session.demo || session.status !== 'ready') return
    try {
      const state = await this.api.get()
      if (state.available && state.latest && readDismissed(this.storage) !== state.latest) {
        this.version = state.latest
      }
    } catch {
      // no notice is better than an error about a notice
    }
  },
  methods: {
    dismiss() {
      try {
        this.storage?.setItem(DISMISSED, this.version)
      } catch {
        // without storage it shows again next time
      }
      this.version = ''
    }
  }
}

/** @returns {Storage|null} */
function browserStorage() {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

/** @param {{getItem: (key: string) => string|null}|null} storage */
function readDismissed(storage) {
  try {
    return storage?.getItem(DISMISSED) ?? null
  } catch {
    return null
  }
}
</script>

<style scoped>
.update-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  padding: var(--space-2) var(--space-4);
  background: var(--color-primary-soft);
  border-bottom: 1px solid var(--color-primary-border);
}
</style>
