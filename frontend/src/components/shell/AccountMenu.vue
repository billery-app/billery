<template>
  <div class="account-menu" role="group" :aria-label="$t('account.menuLabel')">
    <label v-if="session.memberships.length > 1" class="tenant-select">
      <span class="visually-hidden">{{ $t('account.company') }}</span>
      <select :value="session.activeTenantId" :aria-label="$t('account.switchCompany')" @change="switchTenant">
        <option v-for="m in session.memberships" :key="m.tenantId" :value="m.tenantId">
          {{ m.tenantName }}
        </option>
      </select>
    </label>
    <details class="create-company" name="account-actions">
      <summary data-testid="account-create-tenant">{{ $t('noTenant.create') }}</summary>
      <CreateTenantForm v-model:busy="busy" input-id="menu-tenant-name" class="create-panel" />
    </details>
    <details v-if="session.invitations.length" name="account-actions" class="invitations" data-testid="account-invitations">
      <summary>
        {{ $t('account.invitations') }} <span class="count">{{ session.invitations.length }}</span>
      </summary>
      <ul>
        <li v-for="invitation in session.invitations" :key="invitation.id">
          <span><strong>{{ invitation.tenantName }}</strong> – {{ roleLabel(invitation.role) }}</span>
          <button type="button" class="btn btn-primary btn-small" :disabled="busy" @click="accept(invitation)">{{ $t('account.accept') }}</button>
        </li>
      </ul>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </details>
    <button type="button" class="sign-out" @click="signOut">{{ $t('account.signOut') }}</button>
  </div>
</template>

<script>
import CreateTenantForm from './CreateTenantForm.vue'
import { session } from '../../services/platform/session.js'
import { openTenant, setActiveTenant, signOut } from '../../services/platform/authService.js'
import teamService from '../../services/api/teamService.js'
import { roleLabel } from '../../utils/roles.ts'

/**
 * The SaaS part of the navbar: only what does something (create a company, switch the company when there is more
 * than one, accept invitations, sign out). Who is signed in and in which company is shown in
 * Settings → Konto (AccountSettings).
 */
export default {
  name: 'AccountMenu',
  components: { CreateTenantForm },
  data() {
    return { session, busy: false, error: null }
  },
  methods: {
    roleLabel,
    /**
     * Accepts an invitation of a user who already works in a company and opens the joined one
     * (users without a company accept in NoTenantNotice).
     */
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
    switchTenant(event) {
      setActiveTenant(Number(event.target.value))
    },
    signOut() {
      return signOut()
    }
  }
}
</script>

<style scoped>
.account-menu { position: relative; display: flex; align-items: center; gap: 10px; min-width: 0; font-size: 14px; }
.tenant-select select {
  background: var(--color-nav-hover);
  color: var(--color-on-nav);
  border: 1px solid var(--color-nav-border);
  border-radius: 6px;
  padding: 6px 8px;
  font-size: 14px;
  max-width: 14em;
}
.tenant-select select option { color: var(--color-text-strong); }
.sign-out {
  background: transparent;
  color: var(--color-on-nav);
  border: 1px solid var(--color-nav-border-strong);
  border-radius: 6px;
  padding: 6px 10px;
  font-size: 14px;
  cursor: pointer;
}
.sign-out:hover { background: var(--color-nav-hover-strong); }
.invitations { position: relative; }
.create-panel {
  position: absolute;
  right: 0;
  top: calc(100% + 6px);
  z-index: var(--z-sticky);
  width: min(25rem, 92vw);
  max-height: 75vh;
  overflow: auto;
  color: var(--color-text);
  box-shadow: var(--shadow-lg);
}
@media (max-width: 760px) {
  .account-menu { flex-wrap: wrap; justify-content: flex-end; }
  .tenant-select select { max-width: 9em; }
}
details summary {
  list-style: none;
  cursor: pointer;
  color: var(--color-on-nav);
  border: 1px solid var(--color-nav-border-strong);
  border-radius: 6px;
  padding: 6px 10px;
  white-space: nowrap;
}
details summary::-webkit-details-marker { display: none; }
.invitations .count {
  display: inline-block;
  min-width: 1.4em;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--color-warning);
  color: var(--color-text-strong);
  font-weight: 600;
  text-align: center;
}
.invitations ul {
  position: absolute;
  right: 0;
  top: calc(100% + 6px);
  z-index: var(--z-sticky);
  min-width: 18em;
  margin: 0;
  padding: var(--space-2);
  list-style: none;
  background: var(--color-surface);
  color: var(--color-text);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.invitations li { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); padding: var(--space-2); }
.invitations .error { color: var(--color-danger); margin: var(--space-1) 0 0; }
.visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; }
</style>
