import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  SESSION_MARKER,
  TEMPLATE_TOUR_STEPS,
  TOUR_STEPS,
  firstVisible,
  maybeStartTour,
  recordTourSeen,
  runGuidedTour,
  runTemplateTour,
  runTour,
  shouldStartTour,
  startTour
} from './tour.js'
import { guidedTourState, stopGuidedTour } from './guidedTour.ts'
import { session } from '../../services/platform/session.js'
import { applyLanguage } from '../../i18n/index.js'

/** A storage like `sessionStorage`, in memory. */
function memoryStore(initial = {}) {
  const values = { ...initial }
  return {
    getItem: key => (key in values ? values[key] : null),
    setItem: (key, value) => {
      values[key] = String(value)
    },
    values
  }
}

const blockedStore = {
  getItem: () => {
    throw new Error('blocked')
  },
  setItem: () => {
    throw new Error('blocked')
  }
}

function api(state = { seen: false, everySession: false, hasDocuments: false }) {
  return { state: vi.fn().mockResolvedValue(state), save: vi.fn().mockResolvedValue(state) }
}

/** A stand-in for driver.js that records what the tour asks of it. */
function fakeDriver() {
  const fake = { config: null, index: undefined, active: false, calls: [] }
  fake.create = config => {
    fake.config = config
    fake.instance = {
      isActive: () => fake.active,
      getActiveIndex: () => fake.index,
      drive: index => {
        fake.active = true
        fake.index = index
        fake.calls.push(['drive', index])
      },
      moveTo: index => {
        fake.index = index
        fake.calls.push(['moveTo', index])
      },
      destroy: () => {
        fake.active = false
        fake.calls.push(['destroy'])
        config.onDestroyed()
      }
    }
    return fake.instance
  }
  return fake
}

/** A router stand-in with the current route and a recorded push. */
function fakeRouter(path = '/', query = {}) {
  const router = {
    currentRoute: { value: { path, query } },
    push: vi.fn(async target => {
      router.currentRoute.value = { path: target.path, query: target.query || {} }
    })
  }
  return router
}

const flush = () => new Promise(resolve => setTimeout(resolve, 0))

beforeEach(() => {
  session.mode = 'selfhost'
  session.demo = false
  session.status = 'ready'
})

afterEach(() => {
  stopGuidedTour()
  session.mode = 'selfhost'
  session.demo = false
  document.body.innerHTML = ''
})

describe('the stations', () => {
  it('are five, in the agreed order: catalog, invoice, offer to invoice, equipment', () => {
    expect(TOUR_STEPS).toHaveLength(5)
    expect(TOUR_STEPS.map(step => step.route && step.route.path)).toEqual([
      null,
      '/articles-services',
      '/invoices',
      '/invoices',
      '/articles-services'
    ])
    expect(TOUR_STEPS[3].route.query).toEqual({ type: 'offer' })
    expect(TOUR_STEPS[4].route.query).toEqual({ tab: 'equipment' })
    TOUR_STEPS.forEach(step => {
      expect(step.popover.title).toBeTruthy()
      // driver.js writes these as HTML: constants only, no markup
      expect(step.popover.description).not.toMatch(/[<>]/)
    })
  })

  it('point to the shown control: the tabs on a wide screen, the select on a narrow one', () => {
    document.body.innerHTML = '<div data-tour="catalog-tabs"></div><select data-tour="catalog-picker"></select>'
    const [tabs, picker] = document.body.children
    tabs.getClientRects = () => []
    picker.getClientRects = () => [{}]
    expect(firstVisible('[data-tour="catalog-tabs"]', '[data-tour="catalog-picker"]')).toBe(picker)
    tabs.getClientRects = () => [{}]
    expect(firstVisible('[data-tour="catalog-tabs"]', '[data-tour="catalog-picker"]')).toBe(tabs)
    expect(firstVisible('[data-tour="missing"]')).toBeUndefined()
  })
})

describe('the tour language (#15)', () => {
  it('speaks the interface language, read when a station is shown', () => {
    expect(TOUR_STEPS[0].popover.title).toBe('Willkommen bei Billery')
    applyLanguage('en')
    expect(TOUR_STEPS[0].popover.title).toBe('Welcome to Billery')
    expect(TEMPLATE_TOUR_STEPS[0].popover.title).toBe('Your document templates')
    applyLanguage('de')
  })

  it('labels the buttons in the interface language', async () => {
    applyLanguage('en')
    const fake = fakeDriver()
    startTour({ router: fakeRouter(), createDriver: fake.create })
    await flush()
    expect(fake.config.nextBtnText).toBe('Next')
    expect(fake.config.progressText).toBe('{{current}} of {{total}}')
    const footer = document.createElement('div')
    fake.config.onPopoverRender({ footer, footerButtons: document.createElement('div') })
    expect(footer.querySelector('.billery-tour-skip').textContent).toBe('Skip')
    fake.instance.destroy()
    applyLanguage('de')
  })
})

describe('startTour', () => {
  it('opens each station on its page and ends after the last one', async () => {
    const fake = fakeDriver()
    const router = fakeRouter('/customers')
    const onEnd = vi.fn()

    startTour({ router, onEnd, createDriver: fake.create })
    await flush()
    expect(fake.calls).toEqual([['drive', 0]])
    expect(router.push).not.toHaveBeenCalled()
    expect(fake.config.steps.every(step => step.waitForElement > 0)).toBe(true)

    fake.config.onNextClick()
    await flush()
    expect(router.push).toHaveBeenLastCalledWith(TOUR_STEPS[1].route)
    expect(fake.calls.at(-1)).toEqual(['moveTo', 1])

    fake.config.onNextClick() // invoices
    await flush()
    fake.config.onNextClick() // offers: same page, other query
    await flush()
    expect(router.currentRoute.value).toEqual({ path: '/invoices', query: { type: 'offer' } })
    fake.config.onPrevClick()
    await flush()
    expect(router.currentRoute.value.query).toEqual({ type: 'invoice' })
    expect(fake.calls.at(-1)).toEqual(['moveTo', 2])

    fake.config.onNextClick()
    await flush()
    fake.config.onNextClick()
    await flush()
    expect(fake.index).toBe(4)
    expect(onEnd).not.toHaveBeenCalled()

    fake.config.onNextClick() // "Fertig"
    await flush()
    expect(fake.calls.at(-1)).toEqual(['destroy'])
    expect(onEnd).toHaveBeenCalledOnce()
  })

  it('does not navigate when the station is already shown', async () => {
    const fake = fakeDriver()
    const router = fakeRouter('/articles-services', { tab: 'articles' })
    startTour({ router, createDriver: fake.create })
    await flush()
    fake.config.onNextClick()
    await flush()
    expect(router.push).not.toHaveBeenCalled()
    fake.instance.destroy()
  })

  it('stays on the page when a navigation is refused, and still explains the station', async () => {
    const fake = fakeDriver()
    const router = fakeRouter('/')
    router.push = vi.fn().mockRejectedValue(new Error('refused'))
    startTour({ router, createDriver: fake.create })
    await flush()
    fake.config.onNextClick()
    await flush()
    expect(fake.calls.at(-1)).toEqual(['moveTo', 1])
    fake.instance.destroy()
  })

  it('offers a visible "Überspringen" in every station that ends the tour', async () => {
    const fake = fakeDriver()
    const onEnd = vi.fn()
    startTour({ router: fakeRouter(), onEnd, createDriver: fake.create })
    await flush()
    const footer = document.createElement('div')
    fake.config.onPopoverRender({ footer })
    const skip = footer.querySelector('button')
    expect(skip.textContent).toBe('Überspringen')
    skip.click()
    expect(onEnd).toHaveBeenCalledOnce()
  })

  it('ends the tour once even when driver.js does not report it (a skip before the highlight settled)', async () => {
    const fake = fakeDriver()
    const onEnd = vi.fn()
    startTour({ router: fakeRouter(), onEnd, createDriver: fake.create })
    await flush()
    // driver.js calls onDestroyed only after a station's animation; right after it appeared, it does not
    fake.instance.destroy = () => {
      fake.active = false
    }
    const footer = document.createElement('div')
    fake.config.onPopoverRender({ footer })
    footer.querySelector('button').click()
    expect(onEnd).toHaveBeenCalledOnce()
    fake.config.onDestroyed() // a late report changes nothing
    expect(onEnd).toHaveBeenCalledOnce()
  })

  it('ends the tour on ×, Escape or the overlay, which driver.js leaves to onDestroyStarted', async () => {
    const fake = fakeDriver()
    const onEnd = vi.fn()
    startTour({ router: fakeRouter(), onEnd, createDriver: fake.create })
    await flush()
    fake.config.onDestroyStarted()
    expect(fake.calls).toContainEqual(['destroy'])
    expect(onEnd).toHaveBeenCalledOnce()
  })

  it('counts quick clicks from the station it is heading for, not the one driver.js still shows', async () => {
    const fake = fakeDriver()
    let release
    const slow = () => new Promise(resolve => (release = resolve))
    const steps = [
      { route: null, element: 'a', popover: { title: '0', description: '' } },
      { route: null, prepare: slow, element: 'b', popover: { title: '1', description: '' } },
      { route: null, element: 'c', popover: { title: '2', description: '' } }
    ]
    startTour({ router: fakeRouter(), steps, createDriver: fake.create })
    await flush()
    fake.config.onNextClick() // station 1 prepares slowly; driver.js still reports 0
    fake.config.onNextClick() // … so this one must lead to 2, not to 1 again
    await flush()
    release()
    await flush()
    expect(fake.index).toBe(2)
    expect(fake.calls.filter(call => call[0] === 'moveTo')).toEqual([['moveTo', 2]])
  })

  it('does not open a second tour while one runs', async () => {
    const fake = fakeDriver()
    const first = startTour({ router: fakeRouter(), createDriver: fake.create })
    await flush()
    const other = fakeDriver()
    expect(startTour({ router: fakeRouter(), createDriver: other.create })).toBe(first)
    expect(other.config).toBeNull()
    first.destroy()
  })
})

describe('shouldStartTour', () => {
  it('self-host: once, on an installation without documents', async () => {
    const sessionStore = memoryStore()
    expect(await shouldStartTour({ sessionStore, api: api() })).toBe(true)
    expect(
      await shouldStartTour({ sessionStore, api: api({ seen: true, everySession: false, hasDocuments: false }) })
    ).toBe(false)
  })

  it('self-host: not in an installation that already works with documents (an update)', async () => {
    const state = { seen: false, everySession: false, hasDocuments: true }
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: api(state) })).toBe(false)
  })

  it('self-host: in every browser session when switched on, but once per session', async () => {
    const state = { seen: true, everySession: true, hasDocuments: true }
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: api(state) })).toBe(true)
    const started = memoryStore({ [SESSION_MARKER]: '1' })
    expect(await shouldStartTour({ sessionStore: started, api: api(state) })).toBe(false)
  })

  it('self-host: no tour when the server does not answer', async () => {
    const failing = { state: vi.fn().mockRejectedValue(new Error('500')) }
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: failing })).toBe(false)
  })

  it('demo: in every new browser session, without asking the server', async () => {
    session.demo = true
    const server = api({ seen: true, everySession: false, hasDocuments: true })
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: server })).toBe(true)
    expect(server.state).not.toHaveBeenCalled()
    expect(
      await shouldStartTour({ sessionStore: memoryStore({ [SESSION_MARKER]: '1' }), api: server })
    ).toBe(false)
  })

  it('SaaS: once per user, from the preferences instead of /api/tour', async () => {
    session.mode = 'saas'
    const server = api()
    const unseen = { get: vi.fn().mockResolvedValue({ language: 'de', tourSeen: false }) }
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: server, prefs: unseen })).toBe(true)
    const seen = { get: vi.fn().mockResolvedValue({ language: 'de', tourSeen: true }) }
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: server, prefs: seen })).toBe(false)
    const failing = { get: vi.fn().mockRejectedValue(new Error('500')) }
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: server, prefs: failing })).toBe(false)
    expect(server.state).not.toHaveBeenCalled()
  })

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['BOOKKEEPER', true],
    ['ACCOUNTANT', false],
    ['READER', false]
  ])('SaaS: starts for %s only when the role may write (%s)', async (role, starts) => {
    session.mode = 'saas'
    session.activeTenantId = 7
    session.memberships = [{ tenantId: 7, tenantName: 'A', role }]
    try {
      const unseen = { get: vi.fn().mockResolvedValue({ language: 'de', tourSeen: false }) }
      expect(await shouldStartTour({ sessionStore: memoryStore(), api: api(), prefs: unseen })).toBe(starts)
    } finally {
      session.memberships = []
      session.activeTenantId = null
    }
  })

  it('not before the app is ready (sign-in, a user without a company)', async () => {
    session.status = 'no-tenant'
    expect(await shouldStartTour({ sessionStore: memoryStore(), api: api() })).toBe(false)
  })

  it('treats blocked storage as unset instead of failing', async () => {
    session.demo = true
    expect(await shouldStartTour({ sessionStore: blockedStore, api: api() })).toBe(true)
  })
})

describe('recordTourSeen', () => {
  it('self-host stores it for the installation, SaaS for the user, the demo nowhere', async () => {
    const server = api()
    await recordTourSeen({ api: server })
    expect(server.save).toHaveBeenCalledWith({ seen: true })

    session.mode = 'saas'
    const saasServer = api()
    const prefs = { setTourSeen: vi.fn().mockResolvedValue({}) }
    await recordTourSeen({ api: saasServer, prefs })
    expect(prefs.setTourSeen).toHaveBeenCalledWith(true)
    expect(saasServer.save).not.toHaveBeenCalled()

    session.mode = 'selfhost'
    session.demo = true
    const demoServer = api()
    await recordTourSeen({ api: demoServer })
    expect(demoServer.save).not.toHaveBeenCalled()
  })

  it('swallows a failed save: the tour only shows once more', async () => {
    const failing = { save: vi.fn().mockRejectedValue(new Error('500')) }
    await expect(recordTourSeen({ api: failing })).resolves.toBeUndefined()
  })
})

describe('runTour and maybeStartTour', () => {
  it('marks the browser session and records the end', async () => {
    const fake = fakeDriver()
    const sessionStore = memoryStore()
    const server = api()
    runTour(fakeRouter(), { sessionStore, api: server, createDriver: fake.create })
    await flush()
    expect(sessionStore.values[SESSION_MARKER]).toBe('1')
    fake.instance.destroy()
    await flush()
    expect(server.save).toHaveBeenCalledWith({ seen: true })
  })

  it('starts only when the rules say so', async () => {
    const fake = fakeDriver()
    const deps = { sessionStore: memoryStore(), createDriver: fake.create }
    expect(await maybeStartTour(fakeRouter(), { ...deps, api: api({ seen: true, everySession: false, hasDocuments: false }) })).toBe(false)
    expect(fake.config).toBeNull()

    expect(await maybeStartTour(fakeRouter(), { ...deps, api: api() })).toBe(true)
    await flush()
    expect(fake.calls).toEqual([['drive', 0]])
    fake.instance.destroy()
  })
})

describe('from the introductory tour to the templates tour', () => {
  it('offers "Vorlagen-Tour starten" in the last station only, which ends the first tour and starts the second', async () => {
    const fake = fakeDriver()
    const server = api()
    runTour(fakeRouter('/'), { sessionStore: memoryStore(), api: server, createDriver: fake.create })
    await flush()
    const render = () => {
      const footer = document.createElement('div')
      const footerButtons = document.createElement('div')
      footer.appendChild(footerButtons)
      fake.config.onPopoverRender({ footer, footerButtons })
      return footerButtons.querySelector('.billery-tour-follow-up')
    }
    expect(render()).toBeNull()

    for (let i = 0; i < TOUR_STEPS.length - 1; i++) {
      fake.config.onNextClick()
      await flush()
    }
    const followUp = render()
    expect(followUp.textContent).toBe('Vorlagen-Tour starten')

    const introConfig = fake.config
    followUp.click()
    await flush()
    expect(server.save).toHaveBeenCalledWith({ seen: true }) // the first tour counts as seen
    expect(fake.config).not.toBe(introConfig) // a new tour was created …
    expect(fake.config.steps).toHaveLength(TEMPLATE_TOUR_STEPS.length) // … the templates tour
    expect(fake.calls.at(-1)).toEqual(['drive', 0])
    fake.instance.destroy()
  })

  it('also offers "Interaktiv mitmachen" in the first and last station to launch the interactive first steps (#78)', async () => {
    const fake = fakeDriver()
    const server = api()
    const onFinished = vi.fn()
    const router = fakeRouter('/')
    runTour(router, { sessionStore: memoryStore(), api: server, createDriver: fake.create, onFinished })
    await flush()

    // Already offered directly on the welcome station (index 0)
    const firstFooter = document.createElement('div')
    const firstButtons = document.createElement('div')
    firstFooter.appendChild(firstButtons)
    fake.config.onPopoverRender({ footer: firstFooter, footerButtons: firstButtons })
    expect(firstButtons.querySelector('.billery-tour-guided').textContent).toBe('Interaktiv mitmachen')

    for (let i = 0; i < TOUR_STEPS.length - 1; i++) {
      fake.config.onNextClick()
      await flush()
    }
    const footer = document.createElement('div')
    const footerButtons = document.createElement('div')
    footer.appendChild(footerButtons)
    fake.config.onPopoverRender({ footer, footerButtons })

    const guidedBtn = footerButtons.querySelector('.billery-tour-guided')
    expect(guidedBtn.textContent).toBe('Interaktiv mitmachen')
    guidedBtn.click()
    await flush()

    expect(server.save).toHaveBeenCalledWith({ seen: true })
    expect(guidedTourState.active).toBe(true)
    expect(onFinished).not.toHaveBeenCalled()

    stopGuidedTour()
    expect(onFinished).toHaveBeenCalledTimes(1)
  })

  it('runGuidedTour ends an active driver tour before starting the interactive steps', async () => {
    const fake = fakeDriver()
    const router = fakeRouter('/')
    startTour({ router, createDriver: fake.create })
    await flush()
    expect(fake.active).toBe(true)

    runGuidedTour(router)
    expect(fake.active).toBe(false)
    expect(guidedTourState.active).toBe(true)
  })
})

describe('when the tour is over (the first start then offers the company data)', () => {
  it('calls onFinished once when the introductory tour ends, skipped or finished', async () => {
    const fake = fakeDriver()
    const onFinished = vi.fn()
    runTour(fakeRouter('/'), { sessionStore: memoryStore(), api: api(), createDriver: fake.create, onFinished })
    await flush()
    expect(onFinished).not.toHaveBeenCalled()
    fake.instance.destroy()
    expect(onFinished).toHaveBeenCalledTimes(1)
  })

  it('waits for the templates tour when the user went on to it', async () => {
    const fake = fakeDriver()
    const onFinished = vi.fn()
    runTour(fakeRouter('/'), { sessionStore: memoryStore(), api: api(), createDriver: fake.create, onFinished })
    await flush()
    for (let i = 0; i < TOUR_STEPS.length - 1; i++) {
      fake.config.onNextClick()
      await flush()
    }
    const footer = document.createElement('div')
    const footerButtons = document.createElement('div')
    footer.appendChild(footerButtons)
    fake.config.onPopoverRender({ footer, footerButtons })
    footerButtons.querySelector('.billery-tour-follow-up').click()
    await flush()
    expect(onFinished).not.toHaveBeenCalled() // the templates tour runs now
    fake.instance.destroy()
    expect(onFinished).toHaveBeenCalledTimes(1)
  })

  it('passes onFinished on when the tour starts by itself', async () => {
    const fake = fakeDriver()
    const onFinished = vi.fn()
    const started = await maybeStartTour(fakeRouter('/'), { sessionStore: memoryStore(), api: api(), createDriver: fake.create, onFinished })
    expect(started).toBe(true)
    fake.instance.destroy()
    expect(onFinished).toHaveBeenCalledTimes(1)
  })
})

describe('the templates tour', () => {
  it('has six stations on the templates page, the last four in the editor (logo included)', () => {
    expect(TEMPLATE_TOUR_STEPS).toHaveLength(6)
    expect(TEMPLATE_TOUR_STEPS[3].popover.title).toBe('Ihr Logo')
    TEMPLATE_TOUR_STEPS.forEach(step => {
      expect(step.route).toEqual({ path: '/templates' })
      expect(step.popover.description).not.toMatch(/[<>]/)
    })
  })

  it('opens the first template in the editor and closes it again when going back', async () => {
    document.body.innerHTML = '<button data-tour="template-edit"></button>'
    const edit = document.querySelector('[data-tour="template-edit"]')
    const opened = vi.fn(() => {
      document.body.insertAdjacentHTML(
        'beforeend',
        '<div class="template-editor"><button data-tour="editor-cancel"></button></div>'
      )
      document.querySelector('[data-tour="editor-cancel"]').addEventListener('click', () => {
        document.querySelector('.template-editor').remove()
      })
    })
    edit.addEventListener('click', opened)

    const fake = fakeDriver()
    runTemplateTour(fakeRouter('/settings/help'), { createDriver: fake.create })
    await flush()
    expect(document.querySelector('.template-editor')).toBeNull()

    fake.config.onNextClick()
    await flush()
    fake.config.onNextClick() // third station: the editor
    await flush()
    expect(opened).toHaveBeenCalledOnce()
    expect(document.querySelector('.template-editor')).not.toBeNull()

    fake.config.onNextClick() // still the editor: not opened twice
    await flush()
    expect(opened).toHaveBeenCalledOnce()

    fake.config.onPrevClick()
    await flush()
    fake.config.onPrevClick() // back to the list: the editor closes
    await flush()
    expect(document.querySelector('.template-editor')).toBeNull()
    fake.instance.destroy()
  })
})
