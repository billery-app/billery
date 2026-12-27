import { driver } from 'driver.js'
import 'driver.js/dist/driver.css'
import '../../styles/tour.css'
import tourService from '../../services/tour/tourService.js'
import { canWrite } from '../roles.ts'
import { isSaas, session } from '../../services/platform/session.js'
import preferencesApi from '../../services/platform/preferencesService.js'
import { t } from '../../i18n/index.js'
import { startGuidedTour, stopGuidedTour } from './guidedTour.ts'
import { firstVisible, popoverText } from './tourStations.js'
import { TEMPLATE_TOUR_STEPS } from './templateTourSteps.js'

export { firstVisible, TEMPLATE_TOUR_STEPS }

/**
 * The introductory tour (#14): five short stations, from the catalog to an invoice, from an offer
 * to the invoice and its PDF preview, to the equipment and its amortisation. Every station can be
 * skipped; the tour can be started again under Einstellungen → App & Hilfe → Hilfe (and in the demo banner).
 *
 * When it starts by itself:
 * - **demo** (`BILLERY_DEMO=true`): in every new browser session (`sessionStorage`), so every
 *   visitor gets their own tour, whatever the others do in the shared database;
 * - **self-host / desktop**: once per installation (`/api/tour`, `user_settings`), and only while
 *   the installation holds no documents, so an update does not start it in a business that has
 *   long been working with the app; with "Tour bei jedem Start zeigen" in every browser session;
 * - **SaaS**: once per user (`/api/preferences` `tourSeen`, `app_user.tour_seen`), so it does not
 *   start again in every new browser or on every device.
 *
 * A second, shorter tour ({@link TEMPLATE_TOUR_STEPS}) explains the document templates and the
 * editor. It never starts by itself: Einstellungen → App & Hilfe → Hilfe and the templates page start it.
 *
 * The texts come from the message files (`tour.*`, `src/locales/`): driver.js writes title and
 * description as HTML, so nothing from the database or the address may ever go into them.
 */

/** Set in `sessionStorage` when the tour has started in this browser session. */
export const SESSION_MARKER = 'billery.tour.session'
/** How long a station waits for its element (the page may still be loading), in ms. */
const WAIT_FOR_ELEMENT_MS = 3000

/** The stations: where the app goes first (`route`), what is highlighted, what is said. */
export const TOUR_STEPS = [
  {
    route: null,
    element: () => firstVisible('[data-tour="nav"]', '[data-tour="nav-mobile"]'),
    popover: popoverText('tour.intro.welcome')
  },
  {
    route: { path: '/articles-services', query: { tab: 'articles' } },
    element: () => firstVisible('[data-tour="catalog-tabs"]', '[data-tour="catalog-picker"]'),
    popover: popoverText('tour.intro.catalog')
  },
  {
    route: { path: '/invoices', query: { type: 'invoice' } },
    element: '[data-tour="document-new"]',
    popover: popoverText('tour.intro.invoice')
  },
  {
    route: { path: '/invoices', query: { type: 'offer' } },
    element: () => firstVisible('[data-tour="doc-tab-offer"]', '[data-tour="doc-type-picker"]'),
    popover: popoverText('tour.intro.offer')
  },
  {
    route: { path: '/articles-services', query: { tab: 'equipment' } },
    element: () => firstVisible('[data-tour="catalog-equipment"]', '[data-tour="catalog-picker"]'),
    popover: popoverText('tour.intro.equipment')
  }
]


/** The running tour, so a second start (banner and Hilfe at once) does not open two. */
let active = null

/**
 * Whether the router already shows this station's page (path and the given query values).
 * @param {import('vue-router').Router} router
 * @param {{path: string, query?: object}} target
 */
function isCurrent(router, target) {
  const current = router.currentRoute.value
  if (current.path !== target.path) return false
  return Object.entries(target.query || {}).every(([key, value]) => current.query[key] === value)
}

/**
 * Starts the tour now (by hand or because {@link maybeStartTour} decided so).
 * @param {object} options
 * @param {import('vue-router').Router} options.router - opens each station's page
 * @param {Function} [options.onEnd] - called once the tour is finished or skipped
 * @param {Function} [options.createDriver] - driver.js's factory (tests replace it)
 * @param {object[]} [options.steps] - the stations ({@link TOUR_STEPS} or {@link TEMPLATE_TOUR_STEPS})
 * @param {{label: string, run: Function, taken?: boolean}} [options.followUp] - a button in the
 *   last station that ends this tour and starts the next one (the introductory tour leads to the
 *   templates tour); `taken` is set when it was used
 * @param {{label: string, run: Function, taken?: boolean}} [options.secondaryFollowUp] - optional
 *   second follow-up button in the last station (interactive first steps)
 * @returns {object} the driver.js instance
 */
export function startTour({
  router,
  onEnd = () => {},
  createDriver = driver,
  steps = TOUR_STEPS,
  followUp = null,
  secondaryFollowUp = null
}) {
  if (active && active.isActive()) {
    return active
  }
  stopGuidedTour()
  // driver.js calls onDestroyed only once a station's highlight has finished its animation: a
  // click on "Überspringen" (or ×, Escape) right after a station appeared would end the tour
  // unrecorded. So every way out goes through stop(), and end() runs exactly once.
  let ended = false
  const end = () => {
    if (ended) return
    ended = true
    if (active === tour) active = null
    onEnd()
  }
  const stop = () => {
    tour.destroy()
    end()
  }
  const tour = createDriver({
    steps: steps.map(step => ({ element: step.element, popover: step.popover, waitForElement: WAIT_FOR_ELEMENT_MS })),
    popoverClass: 'billery-tour',
    showProgress: true,
    progressText: t('tour.progress'),
    nextBtnText: t('tour.next'),
    prevBtnText: t('tour.previous'),
    doneBtnText: t('tour.done'),
    closeBtnLabel: t('tour.close'),
    allowClose: true,
    stageRadius: 8,
    onPopoverRender: popover => {
      addSkipButton(popover, stop)
      const activeIndex = tour.getActiveIndex()
      const isFirst = activeIndex === 0
      const isLast = activeIndex === steps.length - 1
      if (secondaryFollowUp && (isFirst || isLast)) {
        addFollowUpButton(
          popover,
          secondaryFollowUp.label,
          () => {
            secondaryFollowUp.taken = true
            stop()
            secondaryFollowUp.run()
          },
          'billery-tour-guided'
        )
      }
      if (followUp && isLast) {
        addFollowUpButton(
          popover,
          followUp.label,
          () => {
            followUp.taken = true
            stop() // ends this tour first (records it), so the next one may start
            followUp.run()
          },
          'billery-tour-follow-up'
        )
      }
    },
    onNextClick: () => go(position + 1),
    onPrevClick: () => go(position - 1),
    // ×, Escape and a click on the overlay: driver.js leaves the ending to this hook
    onDestroyStarted: stop,
    onDestroyed: end
  })

  // The station the tour is on or on its way to. Opening a page or preparing a station takes a
  // moment, in which driver.js still reports the previous one: counting from this instead, a quick
  // second click on "Zurück" / "Weiter" goes one further instead of getting lost, and only the
  // latest move shows its station (`moves`).
  let position = 0
  let moves = 0

  /** Opens the station's page if it is another one, then shows the station. */
  async function go(index) {
    if (index >= steps.length) {
      stop()
      return
    }
    if (index < 0) return
    position = index
    const move = ++moves
    const target = steps[index].route
    if (target && !isCurrent(router, target)) {
      try {
        await router.push(target)
      } catch {
        // a refused navigation leaves the app where it is; the station is still explained
      }
    }
    if (steps[index].prepare) await steps[index].prepare()
    if (move !== moves || ended) return // a later click took over, or the tour was ended meanwhile
    if (tour.isActive()) {
      tour.moveTo(index)
    } else {
      tour.drive(index)
    }
  }

  active = tour
  go(0)
  return tour
}

/**
 * "Tour überspringen" as a visible text button in every station (the × alone is easy to miss).
 * @param {{footer: HTMLElement}} popover - driver.js's popover elements
 * @param {() => void} skip
 */
function addSkipButton(popover, skip) {
  const button = document.createElement('button')
  button.type = 'button'
  button.className = 'driver-popover-footer-btn billery-tour-skip'
  button.textContent = t('tour.skip')
  button.addEventListener('click', skip)
  popover.footer.prepend(button)
}

/**
 * The browser's storage, or null where reading it throws (storage blocked); the markers then
 * read as unset.
 * @param {'sessionStorage'|'localStorage'} name
 */
function browserStorage(name) {
  try {
    return window[name]
  } catch {
    return null
  }
}

/**
 * A button of the last station that leads to the next tour, left of "Fertig".
 * @param {{footerButtons: HTMLElement}} popover - driver.js's popover elements
 * @param {string} label
 * @param {() => void} run
 * @param {string} [extraClass]
 */
function addFollowUpButton(popover, label, run, extraClass = 'billery-tour-follow-up') {
  const button = document.createElement('button')
  button.type = 'button'
  button.className = `driver-popover-footer-btn ${extraClass}`
  button.textContent = label
  button.addEventListener('click', run)
  popover.footerButtons.prepend(button)
}

/** Reads a marker; storage can be switched off or full, then the tour behaves as if unset. */
function readMarker(storage, key) {
  try {
    return storage.getItem(key) !== null
  } catch {
    return false
  }
}

function writeMarker(storage, key) {
  try {
    storage.setItem(key, '1')
  } catch {
    // without storage the tour may show again; it never blocks the app
  }
}

/**
 * Whether the tour starts by itself now (see the rules at the top of this file).
 * @param {object} deps
 * @param {Storage} deps.sessionStore
 * @param {{state: Function}} deps.api - `/api/tour` (self-host / desktop)
 * @param {{get: Function}} [deps.prefs] - `/api/preferences` (SaaS: the user's tour state)
 * @returns {Promise<boolean>}
 */
export async function shouldStartTour({ sessionStore, api, prefs = preferencesApi }) {
  if (session.status !== 'ready') return false
  // Before company selection only the account preference applies.
  if (session.activeTenantId != null && !canWrite()) return false
  if (readMarker(sessionStore, SESSION_MARKER)) return false
  if (session.demo) return true
  try {
    if (isSaas()) return !(await prefs.get()).tourSeen
    const state = await api.state()
    return state.everySession || (!state.seen && !state.hasDocuments)
  } catch {
    return false // no answer: rather no tour than one in the way
  }
}

/**
 * Remembers that the tour was finished or skipped: per user in SaaS, per installation in
 * self-host and desktop. The demo remembers nothing beyond the browser session.
 * @param {object} deps
 * @param {{save: Function}} deps.api - `/api/tour` (self-host / desktop)
 * @param {{setTourSeen: Function}} [deps.prefs] - `/api/preferences` (SaaS)
 */
export async function recordTourSeen({ api, prefs = preferencesApi }) {
  if (session.demo) return
  try {
    if (isSaas()) await prefs.setTourSeen(true)
    else await api.save({ seen: true })
  } catch {
    // shown once more next time; nothing the user has to know about
  }
}

/**
 * Starts the tour (by hand: Einstellungen → App & Hilfe → Hilfe, the demo banner) and records the end.
 * @param {import('vue-router').Router} router
 * @param {object} [deps] - storages, API and driver factory (tests replace them), and
 *   `onFinished`: called once the tour is over, finished or skipped, or, when the user went on to
 *   the templates tour, once that one is over (the first start then offers the company data)
 */
export function runTour(router, deps = {}) {
  const { sessionStore = browserStorage('sessionStorage'), api = tourService, prefs = preferencesApi, createDriver, onFinished = () => {} } = deps
  writeMarker(sessionStore, SESSION_MARKER)
  // Taking either follow-up ends this tour too (`taken`); then onFinished waits for the next one.
  const followUp = {
    label: t('tour.toTemplates'),
    taken: false,
    run: () => runTemplateTour(router, { createDriver, onEnd: onFinished })
  }
  const secondaryFollowUp = {
    label: t('tour.toGuided'),
    taken: false,
    run: () => runGuidedTour(router, { onEnd: onFinished })
  }
  return startTour({
    router,
    createDriver,
    onEnd: () => {
      recordTourSeen({ api, prefs })
      if (!followUp.taken && !secondaryFollowUp.taken) onFinished()
    },
    followUp,
    secondaryFollowUp
  })
}

/**
 * Starts the interactive first-steps walkthrough (#78): article → linked service → offer with
 * suggestion → invoice draft & PDF preview. Ends any running driver.js tour first.
 * @param {import('vue-router').Router} router
 * @param {object} [deps]
 * @param {() => void} [deps.onEnd]
 */
export function runGuidedTour(router, deps = {}) {
  if (active && active.isActive()) {
    active.destroy()
  }
  return startGuidedTour(router, { onEnd: deps.onEnd })
}

/**
 * Starts the templates tour (Einstellungen → App & Hilfe → Hilfe, the templates page). It stores nothing: it
 * never starts by itself.
 * @param {import('vue-router').Router} router
 * @param {object} [deps] - the driver factory (tests replace it) and `onEnd`, called when it is over
 */
export function runTemplateTour(router, deps = {}) {
  return startTour({ router, createDriver: deps.createDriver, steps: TEMPLATE_TOUR_STEPS, onEnd: deps.onEnd })
}

/**
 * Called once when the app has started: starts the tour if {@link shouldStartTour} says so.
 * @param {import('vue-router').Router} router
 * @param {object} [deps]
 * @returns {Promise<boolean>} whether it started
 */
export async function maybeStartTour(router, deps = {}) {
  const { sessionStore = browserStorage('sessionStorage'), api = tourService, prefs = preferencesApi } = deps
  if (!(await shouldStartTour({ sessionStore, api, prefs }))) return false
  runTour(router, { ...deps, sessionStore, api, prefs })
  return true
}
