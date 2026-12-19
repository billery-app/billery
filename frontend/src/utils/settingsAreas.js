import { activeRole, isSaas, session } from '../services/platform/session.js'
import { currentLanguage, t } from '../i18n/index.js'
import company from '../assets/settings/company.svg'
import documents from '../assets/settings/documents.svg'
import recurring from '../assets/settings/recurring.svg'
import mail from '../assets/settings/mail.svg'
import data from '../assets/settings/data.svg'
import app from '../assets/settings/app.svg'

/** Only company administrators set defaults. Only owners transfer a SaaS company. */
const canManageDefaults = () => !isSaas() || ['OWNER', 'ADMIN'].includes(activeRole())
const canTransfer = () => !isSaas() || activeRole() === 'OWNER'
const hasLegal = () => !!(session.legal.imprintUrl || session.legal.privacyUrl || session.legal.termsUrl || session.legal.dpaUrl)

/**
 * A menu entry may point at a section of an existing screen. Keep the screen title
 * independent of the shorter label in the menu and resolve both on language changes.
 * @param {string} id
 * @param {string} [to]
 * @param {() => boolean} [available]
 */
function entry(id, to = '/settings/' + id, available = () => true) {
  return {
    id, to, available,
    get title() { return t(`settings.areas.${id}.title`) },
    get description() { return t(`settings.areas.${id}.description`) }
  }
}

/** Each group is one card. The same destinations drive the dialog and mobile page. */
export const SETTINGS_GROUPS = [
  {
    id: 'company', icon: company,
    get title() { return isSaas() ? t('settings.groups.company') : t('settings.areas.owners.title') },
    get description() {
      if (!isSaas()) return t('settings.areas.owners.description')
      return canManageDefaults() ? t('settings.groups.team') : t('settings.groups.account')
    },
    areas: [
      entry('owners', '/owners'),
      entry('tax', '/owners#owner-taxId', () => !isSaas()),
      entry('bank', '/owners#owner-iban', () => !isSaas()),
      entry('account', '/settings/account', isSaas),
      entry('team', '/settings/team', () => isSaas() && canManageDefaults())
    ]
  },
  {
    id: 'documents', icon: documents,
    get title() { return t('settings.areas.templates.title') },
    get description() { return canManageDefaults() ? t('settings.groups.documents') : t('settings.groups.layouts') },
    areas: [
      entry('templates', '/templates'),
      entry('snippets'),
      entry('numbers', '/settings/numbers', canManageDefaults),
      entry('reminders', '/settings/reminders', canManageDefaults)
    ]
  },
  {
    id: 'recurring', icon: recurring,
    get title() { return t('settings.areas.recurring.title') },
    get description() { return t('settings.areas.recurring.description') },
    areas: [
      entry('recurring'),
      entry('newPlan', '/settings/recurring?create=1', () => !isSaas() || activeRole() !== 'READER')
    ]
  },
  {
    id: 'mail', icon: mail,
    get title() { return t('settings.groups.mail') },
    get description() { return t('settings.areas.mail.description') },
    areas: [
      entry('mail', '/settings/mail', canManageDefaults),
      entry('mailTemplates', '/settings/mail#mail-templates', canManageDefaults)
    ]
  },
  {
    id: 'data', icon: data,
    get title() { return t('settings.areas.export.title') },
    get description() {
      if (session.desktop) return t('settings.groups.backups')
      return canTransfer() ? t('settings.areas.export.description') : t('settings.areas.export.auditOnly')
    },
    areas: [
      entry('companyImport', '/settings/export#company-import', canTransfer),
      entry('companyExport', '/settings/export#company-export', canTransfer),
      entry('export'),
      entry('backup', '/settings/backup', () => session.desktop)
    ]
  },
  {
    id: 'app', icon: app,
    get title() { return t('settings.groups.app') },
    get description() {
      const titles = this.areas.filter(area => area.available()).map(area => area.title)
      return new Intl.ListFormat(currentLanguage()).format(titles)
    },
    areas: [
      entry('language'),
      entry('updates', '/settings/updates', () => !isSaas() && !session.demo),
      entry('help'),
      entry('legal', '/settings/legal', hasLegal)
    ]
  }
]

/** Menu labels can be more specific than the bookmarked screen's heading. */
function menuItem(area) {
  let key = area.id
  if (key === 'owners' && !isSaas()) key = 'details'
  if (key === 'recurring' && isSaas() && activeRole() === 'READER') key = 'viewPlans'
  const separate = ['details', 'templates', 'recurring', 'viewPlans', 'mail', 'export'].includes(key)
  return {
    id: area.id, to: area.to,
    title: separate ? t(`settings.menu.${key}.title`) : area.title,
    description: separate ? t(`settings.menu.${key}.description`) : area.description
  }
}

/** Planned transfers are informational rows only, never routes or overview cards. */
export function visibleGroups() {
  return SETTINGS_GROUPS.map(group => ({
    id: group.id, title: group.title, icon: group.icon, description: group.description,
    areas: group.areas.filter(area => area.available()).map(menuItem),
    planned: group.id === 'data' && canTransfer() ? [t('settings.move'), t('settings.datev')] : []
  })).filter(group => group.areas.length)
}

/** @param {string} id The identifier from the route's meta.area. */
export function findArea(id) {
  return SETTINGS_GROUPS.flatMap(group => group.areas).find(area => area.id === id)
}

/** @param {import('vue-router').RouteLocationNormalized} to */
export function guardSettingsArea(to) {
  return findArea(/** @type {string} */ (to.meta.area))?.available() || '/settings'
}
