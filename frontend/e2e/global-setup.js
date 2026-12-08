import { request } from '@playwright/test'

/**
 * Before every run: marks the introductory tour as seen (`PUT /api/tour`) and stores German as
 * the interface language (`PUT /api/preferences`), so neither the tour nor the welcome dialog of
 * the first start (`utils/tour/firstRun.ts`) lies over the screens the specs click through on the empty
 * CI database; the owner form of the first start only follows the tour that started by itself.
 * `tour.spec.js` starts the tour by hand. A SaaS backend has no tour endpoint (404) and needs a
 * sign-in for the preferences (401): nothing to do there.
 * @param {import('@playwright/test').FullConfig} config
 */
export default async function globalSetup(config) {
  const baseURL = config.projects[0].use.baseURL
  const context = await request.newContext({ baseURL })
  try {
    const response = await context.put('/api/tour', {
      headers: { Origin: new URL(baseURL).origin },
      data: { seen: true }
    })
    if (!response.ok() && response.status() !== 404) {
      throw new Error(`marking the tour as seen failed: ${response.status()}`)
    }
    const language = await context.put('/api/preferences', {
      headers: { Origin: new URL(baseURL).origin },
      data: { language: 'de' }
    })
    if (!language.ok() && language.status() !== 401) {
      throw new Error(`storing the interface language failed: ${language.status()}`)
    }
  } finally {
    await context.dispose()
  }
}
