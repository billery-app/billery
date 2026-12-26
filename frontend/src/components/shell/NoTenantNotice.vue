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

    <CreateTenantForm v-model:busy="busy" input-id="tenant-name" />

    <p v-if="error" class="notice-error" role="alert">{{ error }}</p>
    <button type="button" class="btn btn-secondary link" @click="signOut">{{ $t('account.signOut') }}</button>
    <p v-if="session.legal.imprintUrl || session.legal.privacyUrl" class="legal-footer" data-testid="no-tenant-legal">
      <a v-if="session.legal.imprintUrl" :href="session.legal.imprintUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.imprint') }}</a>
      <a v-if="session.legal.privacyUrl" :href="session.legal.privacyUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.privacy') }}</a>
    </p>
  </section>
</template>

<script>
import CreateTenantForm from './CreateTenantForm.vue'
import { session } from '../../services/platform/session.js'
import { openTenant, signOut } from '../../services/platform/authService.js'
import teamService from '../../services/api/teamService.js'
import { roleLabel } from '../../utils/roles.ts'

export default {
  name: 'NoTenantNotice',
  components: { CreateTenantForm },
  data() {
    return { session, busy: false, error: null }
  },
  methods: {
    roleLabel,
    /** Joining and creating a company both reload the app with the new tenant. */
    async accept(invitation) {
      this.busy = true
      this.error = null
      try {
        openTenant((await teamService.acceptInvitation(invitation.id)).tenantId)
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
.legal-footer { margin: 0; display: flex; gap: var(--space-4); font-size: 0.9em; }
.notice-error { margin: 0; padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--color-danger-soft); color: var(--color-danger-hover); }
.link { align-self: flex-start; }
</style>
