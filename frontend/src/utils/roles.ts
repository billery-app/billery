import { t } from '../i18n/index.js'

/** The tenant roles (see `Role` in the backend); their names are in the message files. */
const ROLES = ['OWNER', 'ADMIN', 'ACCOUNTANT', 'READER']

/**
 * @param role OWNER, ADMIN, ACCOUNTANT or READER
 * @returns the label shown to users, in the interface language; an unknown role as it is
 */
export function roleLabel(role: string): string {
  return ROLES.includes(role) ? t(`roles.${role}`) : role
}

/**
 * The roles the acting role may hand out or change: an owner every role, an admin only
 * accountants and readers (the backend enforces the same rule).
 *
 * @param actingRole the role of the user who acts
 * @returns the roles they may assign
 */
export function manageableRoles(actingRole: string | null): string[] {
  if (actingRole === 'OWNER') return ['OWNER', 'ADMIN', 'ACCOUNTANT', 'READER']
  if (actingRole === 'ADMIN') return ['ACCOUNTANT', 'READER']
  return []
}
