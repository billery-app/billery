<template>
  <section class="no-tenant" aria-labelledby="no-tenant-title">
    <h1 id="no-tenant-title">{{ $t('tour.intro.welcome.title') }}</h1>
    <p class="lead">
      <template v-if="session.user">
        {{ $t('noTenant.signedInAs') }} <strong>{{ session.user.email }}</strong>{{ $t('noTenant.noCompanyAfterName') }}
      </template>
      <template v-else>{{ $t('noTenant.noCompany') }}</template>
    </p>

    <div v-if="session.invitations.length" class="card panel" data-testid="invitations">
      <h2>{{ $t('account.invitations') }}</h2>
      <ul>
        <li v-for="invitation in session.invitations" :key="invitation.id">
          <span><strong>{{ invitation.tenantName }}</strong> <span class="badge badge-neutral">{{ roleLabel(invitation.role) }}</span></span>
          <button type="button" class="btn btn-primary btn-small" :disabled="busy" @click="accept(invitation)">{{ $t('account.accept') }}</button>
        </li>
      </ul>
    </div>

    <form class="card panel" data-testid="create-tenant" @submit.prevent="create">
      <h2>{{ $t('noTenant.create') }}</h2>
      <div class="form-group">
        <label for="tenant-name">{{ $t('noTenant.name') }}</label>
        <input id="tenant-name" v-model="name" class="form-control" type="text" maxlength="255" autocomplete="organization" />
      </div>
      <!-- the operator's contract documents, accepted with the company (#36) -->
      <label v-if="session.legal.termsUrl" class="consent">
        <input v-model="acceptTerms" type="checkbox" data-testid="accept-terms" />
        <i18n-t keypath="noTenant.acceptTerms" tag="span" scope="global">
          <template #terms><a :href="session.legal.termsUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.terms') }}</a></template>
          <template #version>{{ session.legal.termsVersion }}</template>
        </i18n-t>
      </label>
      <label v-if="session.legal.dpaUrl" class="consent">
        <input v-model="acceptDpa" type="checkbox" data-testid="accept-dpa" />
        <i18n-t keypath="noTenant.acceptDpa" tag="span" scope="global">
          <template #dpa><a :href="session.legal.dpaUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.dpa') }}</a></template>
          <template #version>{{ session.legal.dpaVersion }}</template>
        </i18n-t>
      </label>
      <button type="submit" class="btn btn-primary" :disabled="busy || !canCreate" data-testid="create-tenant-submit">{{ $t('noTenant.createButton') }}</button>
    </form>

    <p v-if="error" class="notice-error" role="alert">{{ error }}</p>
    <button type="button" class="btn btn-secondary link" @click="signOut">{{ $t('account.signOut') }}</button>
    <p v-if="session.legal.imprintUrl || session.legal.privacyUrl" class="legal-footer" data-testid="no-tenant-legal">
      <a v-if="session.legal.imprintUrl" :href="session.legal.imprintUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.imprint') }}</a>
      <a v-if="session.legal.privacyUrl" :href="session.legal.privacyUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.privacy') }}</a>
    </p>
  </section>
</template>

<script>
import { session } from '../../services/platform/session.js'
import { openTenant, signOut } from '../../services/platform/authService.js'
import teamService from '../../services/api/teamService.js'
import { roleLabel } from '../../utils/roles.ts'

export default {
  name: 'NoTenantNotice',
  data() {
    return { session, name: '', acceptTerms: false, acceptDpa: false, busy: false, error: null }
  },
  computed: {
    /** A name, and every contract document of the operator accepted. */
    canCreate() {
      return !!this.name.trim()
        && (!session.legal.termsUrl || this.acceptTerms)
        && (!session.legal.dpaUrl || this.acceptDpa)
    }
  },
  methods: {
    roleLabel,
    async create() {
      if (!this.canCreate) return
      const accepted = {
        termsVersion: session.legal.termsUrl ? session.legal.termsVersion : undefined,
        dpaVersion: session.legal.dpaUrl ? session.legal.dpaVersion : undefined
      }
      await this.run(async () => openTenant((await teamService.createTenant(this.name.trim(), accepted)).tenantId))
    },
    async accept(invitation) {
      await this.run(async () => openTenant((await teamService.acceptInvitation(invitation.id)).tenantId))
    },
    async run(action) {
      this.busy = true
      this.error = null
      try {
        await action()
      } catch (error) {
        this.error = error.message || this.$t('common.failed')
        this.busy = false
      }
    },
    signOut() {
      return signOut()
    }
  }
}
</script>

<style scoped>
.no-tenant { max-width: 40em; margin: 6vh auto; padding: 0 var(--space-5); line-height: 1.5; display: flex; flex-direction: column; gap: var(--space-4); }
.no-tenant h1 { margin: 0; font-size: var(--font-size-2xl); color: var(--color-text); }
.lead { margin: 0; color: var(--color-text-muted); }
.panel { display: flex; flex-direction: column; gap: var(--space-3); }
.panel h2 { margin: 0; font-size: var(--font-size-lg); color: var(--color-text); }
.panel ul { list-style: none; margin: 0; padding: 0; }
.panel li { display: flex; justify-content: space-between; align-items: center; gap: var(--space-3); padding: var(--space-2) 0; border-top: 1px solid var(--color-border); }
.panel li:first-child { border-top: none; }
.form-group { display: flex; flex-direction: column; gap: var(--space-1); }
.consent { display: flex; align-items: flex-start; gap: var(--space-2); cursor: pointer; }
.consent input { margin-top: 0.25em; }
.legal-footer { margin: 0; display: flex; gap: var(--space-4); font-size: 0.9em; }
.form-group label { font-weight: var(--font-weight-medium); color: var(--color-text); }
.panel > .btn { align-self: flex-start; }
.notice-error { margin: 0; padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--color-danger-soft); color: var(--color-danger-hover); }
.link { align-self: flex-start; }
</style>
