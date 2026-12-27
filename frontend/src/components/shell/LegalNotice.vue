<template>
  <div v-if="state && state.pending && state.mayAccept" class="legal-notice" role="status" data-testid="legal-notice">
    <div class="legal-notice-text">
      <strong>{{ $t('legalNotice.title') }}</strong>
      <span>{{ $t('legalNotice.text') }}</span>
      <span class="legal-notice-links">
        <a v-if="state.termsUrl" :href="state.termsUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.terms') }} ({{ $t('legal.version', { version: state.termsVersion }) }})</a>
        <a v-if="state.dpaUrl" :href="state.dpaUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.dpa') }} ({{ $t('legal.version', { version: state.dpaVersion }) }})</a>
      </span>
    </div>
    <button v-if="tenantWritable()" type="button" class="btn btn-primary btn-small" :disabled="busy" data-testid="legal-notice-accept" @click="accept">
      {{ $t('legalNotice.accept') }}
    </button>
    <p v-if="error" class="legal-notice-error" role="alert">{{ error }}</p>
  </div>
</template>

<script>
import teamService from '../../services/api/teamService.js'
import { tenantWritable, isSaas, session } from '../../services/platform/session.js'
import { canActAsOwner } from '../../utils/roles.ts'

/**
 * Asks the owner of the active company to accept a new version of the operator's terms or
 * AV-Vertrag (#36): a narrow notice under the navigation with the documents and "Ich stimme zu"
 * (`POST /api/tenant/legal/accept`, recorded in the administration log). Nothing is blocked while
 * it is open; the owners were also told by mail. Only in SaaS, only for owners, only while
 * `GET /api/tenant/legal` says `pending`.
 */
export default {
  name: 'LegalNotice',
  props: {
    /** The team service (tests replace it). */
    api: { type: Object, default: () => teamService }
  },
  data() {
    return { state: null, busy: false, error: '' }
  },
  async mounted() {
    if (!isSaas() || session.status !== 'ready' || !canActAsOwner()) return
    try {
      this.state = await this.api.legalState()
    } catch {
      this.state = null
    }
  },
  methods: {
    tenantWritable,
    async accept() {
      this.busy = true
      this.error = ''
      try {
        this.state = await this.api.acceptLegal({
          termsVersion: this.state.termsVersion,
          dpaVersion: this.state.dpaVersion
        })
      } catch {
        this.error = this.$t('legalNotice.failed')
      } finally {
        this.busy = false
      }
    }
  }
}
</script>

<style scoped>
.legal-notice {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-4);
  padding: var(--space-3) var(--space-4);
  background: var(--color-primary-soft);
  border-bottom: 1px solid var(--color-primary-border);
}
.legal-notice-text { display: flex; flex-direction: column; gap: var(--space-1); flex: 1 1 24em; }
.legal-notice-links { display: flex; flex-wrap: wrap; gap: var(--space-3); }
.legal-notice-error { margin: 0; flex-basis: 100%; color: var(--color-danger); }
</style>
