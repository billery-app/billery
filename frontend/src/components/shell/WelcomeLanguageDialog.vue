<template>
  <div class="modal-backdrop" data-testid="welcome-language">
    <div
      class="modal-panel welcome-panel"
      role="dialog"
      aria-modal="true"
      aria-labelledby="welcome-title"
    >
      <h2 id="welcome-title">{{ $t('welcome.title') }}</h2>
      <p class="muted">{{ $t('welcome.text') }}</p>
      <div class="welcome-options" role="radiogroup" :aria-label="$t('language.heading')">
        <label v-for="option in languages" :key="option.code" class="welcome-option" :class="{ selected: option.code === selected }">
          <input
            v-model="selected"
            type="radio"
            name="welcome-language"
            :value="option.code"
            :data-testid="`welcome-language-${option.code}`"
          />
          <!-- the language's own name, the same in every language -->
          <span lang="und">{{ option.label }}</span>
        </label>
      </div>
      <p class="muted small">{{ $t('welcome.later') }}</p>
      <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
      <div class="form-actions">
        <button type="button" class="btn btn-primary" :disabled="busy" data-testid="welcome-continue" @click="confirm">
          {{ $t('welcome.continue') }}
        </button>
      </div>
    </div>
  </div>
</template>

<script>
import preferencesService from '../../services/platform/preferencesService.js'
import { applyLanguage, LANGUAGES } from '../../i18n/index.js'
import { browserLanguage } from '../../utils/tour/firstRun.ts'

/**
 * The first question of the first start (`utils/tour/firstRun.ts`): the language of the interface.
 * Preselected from the browser; choosing switches the dialog at once, "Weiter" stores it
 * (`PUT /api/preferences`) and emits `done`. When storing fails the language stays for this visit
 * and the dialog closes after saying so with "Weiter" a second time: the app is never blocked, and
 * the next start asks again.
 */
export default {
  name: 'WelcomeLanguageDialog',
  props: {
    /** The preferences service (tests replace it). */
    api: { type: Object, default: () => preferencesService },
    /** The preselected language; the browser's by default. */
    initial: { type: String, default: () => browserLanguage() }
  },
  emits: ['done'],
  data() {
    return { languages: LANGUAGES, selected: applyLanguage(this.initial), busy: false, error: null }
  },
  watch: {
    selected(code) {
      applyLanguage(code)
    }
  },
  methods: {
    /** Stores the language; a second "Weiter" after a failure goes on without it. */
    async confirm() {
      if (this.error) {
        this.$emit('done', this.selected)
        return
      }
      this.busy = true
      try {
        const stored = await this.api.setLanguage(this.selected)
        this.$emit('done', applyLanguage(stored.language))
      } catch {
        this.error = this.$t('language.saveFailed')
      } finally {
        this.busy = false
      }
    }
  }
}
</script>

<style scoped>
.welcome-panel { max-width: 420px; display: flex; flex-direction: column; gap: var(--space-4); }
.welcome-panel h2 { margin: 0; }
.muted { margin: 0; color: var(--color-text-muted); }
.small { font-size: 0.9em; }
.welcome-options { display: flex; flex-direction: column; gap: var(--space-2); }
.welcome-option {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  cursor: pointer;
  font-size: 1.05em;
}
.welcome-option.selected { border-color: var(--color-primary); background: var(--color-primary-soft); }
.form-actions { display: flex; justify-content: flex-end; }
</style>
