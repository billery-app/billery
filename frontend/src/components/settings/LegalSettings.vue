<template>
  <section class="settings-section" data-testid="legal-settings">
    <div class="card legal-card">
      <p class="muted">{{ $t('legal.hint') }}</p>
      <ul class="legal-links">
        <li v-if="legal.imprintUrl">
          <a :href="legal.imprintUrl" target="_blank" rel="noopener noreferrer" data-testid="legal-imprint">{{ $t('legal.imprint') }}</a>
        </li>
        <li v-if="legal.privacyUrl">
          <a :href="legal.privacyUrl" target="_blank" rel="noopener noreferrer" data-testid="legal-privacy">{{ $t('legal.privacy') }}</a>
        </li>
        <li v-if="legal.termsUrl">
          <a :href="legal.termsUrl" target="_blank" rel="noopener noreferrer" data-testid="legal-terms">{{ $t('legal.terms') }}</a>
          <span class="muted"> · {{ $t('legal.version', { version: legal.termsVersion }) }}</span>
        </li>
        <li v-if="legal.dpaUrl">
          <a :href="legal.dpaUrl" target="_blank" rel="noopener noreferrer" data-testid="legal-dpa">{{ $t('legal.dpa') }}</a>
          <span class="muted"> · {{ $t('legal.version', { version: legal.dpaVersion }) }}</span>
        </li>
      </ul>
    </div>
  </section>
</template>

<script>
import { session } from '../../services/platform/session.js'

/**
 * Einstellungen → App & Hilfe → Impressum & Datenschutz: the operator's imprint and privacy policy (every mode,
 * #36: a public self-host such as the demo names its operator too) and, in SaaS, the terms and
 * AV-Vertrag (with their current versions), as configured with `BILLERY_LEGAL_*` (only `https`
 * addresses reach the app, `services/platform/authService.js`). The pages live on the operator's website
 * and open in a new tab. In the settings rather than in the navigation, so the phone layout stays
 * free; the area is shown only when at least one document is configured.
 */
export default {
  name: 'LegalSettings',
  computed: {
    legal() {
      return session.legal
    }
  }
}
</script>

<style scoped>
.legal-card { display: flex; flex-direction: column; gap: var(--space-3); }
.muted { margin: 0; color: var(--color-text-muted); }
.legal-links { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: var(--space-2); }
.legal-links a { font-size: 1.05em; }
</style>
