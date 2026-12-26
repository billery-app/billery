import { tenantWritable, activeRole, isSaas, session } from '../../services/platform/session.js'
import { hasChosenLanguage } from '../../services/platform/preferencesService.js'
import ownerService from '../../services/api/ownerService.js'
import { LANGUAGES } from '../../i18n/index.js'

/**
 * The first start of the app, in this order (`App.vue` runs it once the router is ready):
 *
 * 1. **Language:** while none is stored (self-host / desktop: for the installation, SaaS: for the
 *    account), a welcome dialog asks for it, preselected from the browser's languages.
 * 2. **Introductory tour:** as before (`utils/tour/tour.js`, its own rules).
 * 3. **Company data:** after the tour that started by itself (finished, skipped, or after the
 *    templates tour it led to), when no owner exists yet, the owner form opens with a short
 *    explanation and "Später". It is offered only in that chain, never on every start. Afterwards, use the
 *    company menu under Settings.
 *
 * The public demo does neither (it has its data, and its language is shared by every visitor);
 * in SaaS a reader, who may not write the company data, is not offered the form.
 */

/** The owner list, as far as the first start needs it (tests replace it). */
interface OwnerList {
  getOwners(): Promise<{ data: unknown }>
}

/**
 * Whether the welcome dialog asks for the interface language now.
 * @param chosen - whether a language is stored ({@link hasChosenLanguage})
 */
export function shouldAskLanguage(chosen: boolean = hasChosenLanguage()): boolean {
  return session.status === 'ready' && !session.demo && !chosen
}

/**
 * The language the welcome dialog preselects: the first of the browser's languages the app
 * offers, English for any other browser (a French or Polish user reads English more likely than
 * German).
 * @param preferred - the browser's languages, most wanted first (`navigator.languages`)
 */
export function browserLanguage(preferred: readonly string[] = navigatorLanguages()): string {
  for (const tag of preferred) {
    const code = tag.toLowerCase().split('-')[0]
    if (LANGUAGES.some(option => option.code === code)) return code
  }
  return 'en'
}

function navigatorLanguages(): readonly string[] {
  if (typeof navigator === 'undefined') return []
  return navigator.languages?.length ? navigator.languages : [navigator.language].filter(Boolean)
}

/**
 * Whether the owner form is offered after the tour: no owner exists yet and the user may create
 * one. A failed request offers nothing (the first start must never stand in the way).
 * @param api - the owner service
 */
export async function shouldOfferOwner(api: OwnerList = ownerService): Promise<boolean> {
  if (session.status !== 'ready' || session.demo) return false
  if (!tenantWritable() || (isSaas() && activeRole() === 'READER')) return false
  try {
    const { data } = await api.getOwners()
    return Array.isArray(data) && data.length === 0
  } catch {
    return false
  }
}
