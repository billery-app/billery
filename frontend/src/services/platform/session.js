import { reactive } from 'vue'

/**
 * What the app knows about how it is operated and who is using it.
 *
 * - `mode`: `selfhost` (no sign-in, the default) or `saas` (OIDC sign-in, several tenants)
 * - `desktop`: the desktop app (Tauri, H2 file database): shows the backup settings
 * - `version`: the released version of the backend (`0.2.0`), `dev` for any other build
 * - `legal`: the operator's legal documents (SaaS, `https` addresses or empty): imprint and privacy
 *   policy (linked), terms and AV-Vertrag with their versions (linked and accepted when a company
 *   is created, #36)
 * - `demo`: a public demo (`BILLERY_DEMO=true`): shows the demo banner, starts the tour in every
 *   browser session and hides the mail dispatch, which the server refuses there
 * - `status`: `loading` while the sign-in runs, `ready` when the app may show its pages,
 *   `no-tenant` when the user is signed in but belongs to no tenant yet
 * - `user`: `{ id, email }` of the signed-in user (SaaS only)
 * - `memberships`: `[{ tenantId, tenantName, role, status }]` (SaaS only)
 * - `invitations`: open invitations addressed to the user, `[{ id, tenantId, tenantName, role }]`
 * - `activeTenantId`: the tenant every API call acts in (SaaS only)
 *
 * Only identifying data lives here, never a token: the access token stays inside the OIDC client,
 * in memory.
 */
export const session = reactive({
  mode: 'selfhost',
  desktop: false,
  demo: false,
  version: '',
  /** Self-host / desktop: newer release version reported by `/api/updates`, empty when none. */
  availableUpdate: '',
  /** Self-host: the operator's support address (`BILLERY_SUPPORT_EMAIL`), empty when none. */
  supportEmail: '',
  legal: { imprintUrl: '', privacyUrl: '', termsUrl: '', termsVersion: '', dpaUrl: '', dpaVersion: '' },
  status: 'loading',
  user: null,
  memberships: [],
  invitations: [],
  activeTenantId: null
})

/**
 * The signed-in user's role in the active tenant (SaaS), `null` otherwise.
 * @returns {string|null} - OWNER, ADMIN, BOOKKEEPER, ACCOUNTANT or READER
 */
export function activeRole() {
  const membership = session.memberships.find(m => m.tenantId === session.activeTenantId)
  return membership ? membership.role : null
}

/** Status of the selected company. Older servers omit it and enforce writes themselves. */
export function tenantStatus() {
  return isSaas() ? session.memberships.find(m => m.tenantId === session.activeTenantId)?.status ?? 'ACTIVE' : 'ACTIVE'
}

/** Company-level permission, independent of the member's role. */
export function tenantWritable() {
  return tenantStatus() === 'ACTIVE'
}

/** Convenience for templates and guards. */
export function isSaas() {
  return session.mode === 'saas'
}

/**
 * Syncs whether a newer release is available from an `/api/updates` response (self-host / desktop).
 * @param {{ available?: boolean, latest?: string } | null | undefined} state
 */
export function setAvailableUpdate(state) {
  session.availableUpdate = state?.available && state.latest ? state.latest : ''
}
