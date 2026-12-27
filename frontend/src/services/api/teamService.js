// @ts-check
import { apiClient } from '../platform/baseService.js'

/**
 * Sign-up, members, invitations and closing of a tenant (SaaS mode). The acting tenant is the one
 * the shared `apiClient` names in `X-Tenant-Id`; sign-up and accepting an invitation need none.
 */
export default {
  /**
   * Creates a tenant with the signed-in user as its owner. When the operator has terms or an
   * AV-Vertrag, the versions the user accepted go along (#36); the server refuses old ones.
   * @param {string} name - The company's name
   * @param {{termsVersion?: string, dpaVersion?: string}} [accepted] - The accepted versions
   * @returns {Promise<{tenantId: number}>}
   */
  async createTenant(name, accepted = {}) {
    return (await apiClient.post('/tenants', { name, termsVersion: accepted.termsVersion || null, dpaVersion: accepted.dpaVersion || null })).data
  },

  /**
   * Whether the active company has accepted the current terms and AV-Vertrag (#36).
   * @returns {Promise<{required: boolean, pending: boolean, mayAccept: boolean, termsUrl: string, termsVersion: string, dpaUrl: string, dpaVersion: string}>}
   */
  async legalState() {
    return (await apiClient.get('/tenant/legal')).data
  },

  /**
   * The owner accepts the current versions for the active company.
   * @param {{termsVersion: string, dpaVersion: string}} versions
   * @returns {Promise<{pending: boolean}>}
   */
  async acceptLegal(versions) {
    return (await apiClient.post('/tenant/legal/accept', versions)).data
  },

  /**
   * Accepts an invitation addressed to the signed-in user's verified address.
   * @param {string} id - The invitation
   * @returns {Promise<{tenantId: number}>} - The tenant that was joined
   */
  async acceptInvitation(id) {
    return (await apiClient.post(`/invitations/${id}/accept`)).data
  },

  /** @returns {Promise<Array<{userId: string, email: string, displayName: string|null, role: string}>>} */
  async members() {
    return (await apiClient.get('/tenant/members')).data
  },

  /**
   * @param {string} userId
   * @param {string} role - OWNER, ADMIN, BOOKKEEPER, ACCOUNTANT or READER
   * @returns {Promise<import('axios').AxiosResponse<void>>}
   */
  changeRole(userId, role) {
    return apiClient.put(`/tenant/members/${userId}`, { role })
  },

  /**
   * Removes a member; with the user's own id it leaves the tenant. @param {string} userId
   * @returns {Promise<import('axios').AxiosResponse<void>>}
   */
  removeMember(userId) {
    return apiClient.delete(`/tenant/members/${userId}`)
  },

  /**
   * The administration log of the active tenant, newest first (owners and administrators).
   * @returns {Promise<Array<{id: number, occurredAt: string, action: string, details: ?string, actor: ?string}>>}
   */
  async auditLog() {
    return (await apiClient.get('/tenant/audit')).data
  },

  /** @returns {Promise<Array<{id: string, email: string, role: string, expiresAt: string}>>} */
  async invitations() {
    return (await apiClient.get('/tenant/invitations')).data
  },

  /**
   * @param {string} email
   * @param {string} role
   * @returns {Promise<{id: string, email: string, role: string, createdAt: string, expiresAt: string, mailSent: boolean, mailProblem: string|null, mailProblemCode: string|null}>}
   */
  async invite(email, role) {
    return (await apiClient.post('/tenant/invitations', { email, role })).data
  },

  /**
   * @param {string} id - The invitation to withdraw
   * @returns {Promise<import('axios').AxiosResponse<void>>}
   */
  revokeInvitation(id) {
    return apiClient.delete(`/tenant/invitations/${id}`)
  },

  /**
   * Closes the active tenant (owner only): it keeps its data but becomes read-only.
   * @returns {Promise<import('axios').AxiosResponse<{status: 'CLOSED'}>>}
   */
  closeTenant() {
    return apiClient.post('/tenant/close')
  }
}
