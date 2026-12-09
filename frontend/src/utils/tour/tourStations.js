import { t } from '../../i18n/index.js'

/**
 * What every tour station is made of (#14), shared by the introductory tour (`tour.js`), the
 * templates tour (`templateTourSteps.js`) and the first-steps bar (`GuidedTourBar.vue`): the
 * element a station points at and its texts.
 */

/**
 * The first of the given elements that is shown: the desktop layout and the narrow layout have
 * different controls (tabs or a select, the top or the bottom navigation).
 * @param {...string} selectors
 * @returns {Element|undefined} undefined while none is shown (driver.js then waits, and finally
 *   shows the station in the middle of the screen)
 */
export function firstVisible(...selectors) {
  for (const selector of selectors) {
    const element = document.querySelector(selector)
    if (element && element.getClientRects().length > 0) {
      return element
    }
  }
  return undefined
}

/**
 * A station's title and text from the message files, read when driver.js renders the station,
 * so the tour speaks the current interface language.
 * @param {string} key - e.g. `tour.intro.welcome` (with `.title` and `.description` below it)
 * @returns {{title: string, description: string}}
 */
export function popoverText(key) {
  return {
    get title() {
      return t(`${key}.title`)
    },
    get description() {
      return t(`${key}.description`)
    }
  }
}
