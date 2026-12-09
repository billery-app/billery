import { test, expect } from '@playwright/test'

/**
 * The first start of a fresh installation (#14, `utils/tour/firstRun.ts`): the welcome dialog asks for
 * the language, then the introductory tour starts by itself, and after it the company data are
 * offered with "Später". The suite runs against one shared database that the other specs fill (and
 * `global-setup.js` marks the tour as seen), so this spec answers the four reads that decide the
 * first start as a fresh installation would (`page.route`) and keeps the two writes away from the
 * server: what is tested is the SPA's chain, not the shared state, and running in parallel with the
 * other specs changes nothing for them.
 */

const FRESH_TOUR = { seen: false, everySession: false, hasDocuments: false }

function watch(page) {
  const problems = []
  page.on('console', message => {
    if (message.type() === 'error') problems.push(`console: ${message.text()}`)
  })
  page.on('pageerror', error => problems.push(`pageerror: ${error.message}`))
  page.on('response', response => {
    const url = new URL(response.url())
    if (url.pathname.startsWith('/api/') && response.status() >= 400) {
      problems.push(`${response.status()} ${response.request().method()} ${url.pathname}`)
    }
  })
  return problems
}

/**
 * Answers the first-start reads as a fresh installation and records the writes instead of sending
 * them.
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<{language: string[], tour: object[]}>} what the app tried to store
 */
async function freshInstallation(page) {
  const stored = { language: [], tour: [] }
  let language = null
  await page.route('**/api/preferences', async route => {
    if (route.request().method() === 'PUT') {
      const body = route.request().postDataJSON()
      if (body.language) {
        language = body.language
        stored.language.push(body.language)
      }
    }
    await route.fulfill({ json: { language, tourSeen: false } })
  })
  await page.route('**/api/tour', async route => {
    if (route.request().method() === 'PUT') {
      stored.tour.push(route.request().postDataJSON())
      await route.fulfill({ json: { ...FRESH_TOUR, seen: true } })
      return
    }
    await route.fulfill({ json: FRESH_TOUR })
  })
  await page.route('**/api/owners', route =>
    route.request().method() === 'GET' ? route.fulfill({ json: [] }) : route.continue()
  )
  return stored
}

test('a fresh installation asks for the language, starts the tour and then offers the company data', async ({ page }) => {
  const problems = watch(page)
  const stored = await freshInstallation(page)
  await page.goto('/')

  // 1. the language, preselected from the browser (Playwright's Chrome is English)
  await expect(page.getByTestId('welcome-language')).toBeVisible()
  await page.getByTestId('welcome-language-de').click()
  await page.getByTestId('welcome-continue').click()
  await expect(page.getByTestId('welcome-language')).toHaveCount(0)
  expect(stored.language).toEqual(['de'])

  // 2. the introductory tour starts by itself, in the chosen language
  const popover = page.locator('.driver-popover')
  await expect(popover.locator('.driver-popover-title')).toHaveText('Willkommen bei Billery')
  await popover.getByRole('button', { name: 'Überspringen' }).click()
  await expect(popover).toHaveCount(0)
  await expect.poll(() => stored.tour).toEqual([{ seen: true }])

  // 3. after it, the company data with an explanation and "Später"
  await expect(page.getByTestId('owner-intro')).toBeVisible()
  await page.getByTestId('owner-cancel').click()
  await expect(page.getByTestId('owner-intro')).toHaveCount(0)

  // a reload in the same browser session neither asks again nor restarts the tour
  await page.reload()
  await expect(page.getByTestId('welcome-language')).toHaveCount(0)
  await expect(popover).toHaveCount(0)
  expect(problems).toEqual([])
})

test('an installation that already holds documents (an update) gets no tour and no company form', async ({ page }) => {
  const problems = watch(page)
  await page.route('**/api/tour', route =>
    route.fulfill({ json: { seen: false, everySession: false, hasDocuments: true } })
  )
  const decided = page.waitForResponse(response => new URL(response.url()).pathname === '/api/tour')
  await page.goto('/')
  await decided
  await expect(page.getByTestId('welcome-language')).toHaveCount(0) // German is stored (global-setup.js)
  await expect(page.locator('.driver-popover')).toHaveCount(0)
  await expect(page.getByTestId('owner-intro')).toHaveCount(0)
  expect(problems).toEqual([])
})
