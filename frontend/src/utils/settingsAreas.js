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
 * @typedef {object} SettingsTab
 * @property {string} id
 * @property {string} to
 * @property {string} title
 * @property {string} description
 */

/**
 * @typedef {object} VisibleSettingsGroup
 * @property {string} id
 * @property {string} title
 * @property {string} icon
 * @property {string} description
 * @property {string} to
 * @property {SettingsTab[]} areas
 */

/**
 * A tab entry may point at a dedicated route or a tab query on an existing screen. Keep the
 * screen title independent of the shorter tab label and resolve both on language changes.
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

/** Each group is one card on the overview and a tabbed sub-page when it has multiple areas. */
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
      entry('recurring')
    ]
  },
  {
    id: 'mail', icon: mail,
    get title() { return t('settings.groups.mail') },
    get description() { return t('settings.areas.mail.description') },
    areas: [
      entry('mail', '/settings/mail', canManageDefaults),
      entry('mailTemplates', '/settings/mail?tab=templates', canManageDefaults)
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
      entry('export'),
      entry('companyExport', '/settings/export?tab=company-export', canTransfer),
      entry('companyImport', '/settings/export?tab=company-import', canTransfer),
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

/** Tab labels can be more specific than the group title. */
function tabItem(area) {
  const separate = ['templates', 'mail', 'export'].includes(area.id)
  return {
    id: area.id, to: area.to,
    title: separate ? t(`settings.menu.${area.id}.title`) : area.title,
    description: separate ? t(`settings.menu.${area.id}.description`) : area.description
  }
}

/**
 * Visible overview cards with their first available destination and permitted tabs.
 * @returns {VisibleSettingsGroup[]}
 */
export function visibleGroups() {
  return SETTINGS_GROUPS.map(group => {
    const areas = group.areas.filter(area => area.available()).map(tabItem)
    return {
      id: group.id, title: group.title, icon: group.icon, description: group.description,
      to: areas[0]?.to || '/settings',
      areas
    }
  }).filter(group => group.areas.length > 0)
}

/**
 * Returns the visible settings group that contains the given area id.
 * @param {string} areaId
 * @returns {VisibleSettingsGroup | null}
 */
export function groupForArea(areaId) {
  return visibleGroups().find(group => group.areas.some(area => area.id === areaId)) || null
}

/**
 * First permitted route for a group id (used to redirect `/settings/group/<id>`).
 * @param {string} groupId
 * @returns {string}
 */
export function groupHome(groupId) {
  return visibleGroups().find(group => group.id === groupId)?.to || '/settings'
}

/** @param {string} id The identifier from the route's meta.area. */
export function findArea(id) {
  return SETTINGS_GROUPS.flatMap(group => group.areas).find(area => area.id === id)
}

/** @param {import('vue-router').RouteLocationNormalized} to */
export function guardSettingsArea(to) {
  return findArea(/** @type {string} */ (to.meta.area))?.available() || '/settings'
}
