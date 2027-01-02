import { t } from '../i18n/index.js'
import { activeRole, isSaas } from '../services/platform/session.js'

const management = [
  'EDIT_DOCUMENTS', 'EXPORT_GOBD', 'EXPORT_AUDIT_PACKAGE', 'MANAGE_COMPANY_PROFILE',
  'MANAGE_TEMPLATES', 'MANAGE_SETTINGS', 'MANAGE_TEAM'
] as const
type Capability = typeof management[number] | 'OWNER_ACTIONS'

const grants = new Map<string, readonly Capability[]>([
  ['OWNER', [...management, 'OWNER_ACTIONS']],
  ['ADMIN', management],
  ['BOOKKEEPER', ['EDIT_DOCUMENTS', 'EXPORT_GOBD']],
  ['ACCOUNTANT', ['EXPORT_GOBD', 'EXPORT_AUDIT_PACKAGE']],
  ['READER', []]
])

/** Unknown memberships have no grants. The parity fixture also checks the backend mapping. */
export function capabilitiesOf(role: string | null): readonly Capability[] {
  return role ? grants.get(role) ?? [] : []
}

/** Show the stored code unchanged if a newer server introduces another role. */
export function roleLabel(role: string): string {
  return grants.has(role) ? t(`roles.${role}`) : role
}

/** Team managers can assign subordinate roles. Owners can also appoint managers. */
export function manageableRoles(actingRole: string | null): string[] {
  const capabilities = capabilitiesOf(actingRole)
  if (!capabilities.includes('MANAGE_TEAM')) return []
  return [...grants.keys()].filter(role =>
    capabilities.includes('OWNER_ACTIONS') || !capabilitiesOf(role).includes('MANAGE_TEAM'))
}

/** Self-host and desktop have one unrestricted user. Tenant status is checked separately. */
function has(capability: Capability): boolean {
  return !isSaas() || capabilitiesOf(activeRole()).includes(capability)
}

/** Document and catalogue work including payments and dispatch. */
export const canWrite = () => has('EDIT_DOCUMENTS')
/** Company settings including SMTP accounts. */
export const canManage = () => has('MANAGE_SETTINGS')
/** Company profile including payment details. */
export const canEditProfile = () => has('MANAGE_COMPANY_PROFILE')
/** Members, invitations and audit log. */
export const canManageTeam = () => has('MANAGE_TEAM')
/** Period-based archive for a tax audit. */
export const canExportGobd = () => has('EXPORT_GOBD')
/** Tax audit package: GoBD archive, Verfahrensdokumentation and change log. */
export const canExportAuditPackage = () => has('EXPORT_AUDIT_PACKAGE')
/** Company transfer, closure and acceptance of terms. */
export const canActAsOwner = () => has('OWNER_ACTIONS')
