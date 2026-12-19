import { test, expect } from '@playwright/test'

/**
 * Smoke test of the built product: SPA + API served by the backend, used in a real browser.
 * Every test fails on a console error, an uncaught exception, a Content-Security-Policy violation
 * or an /api response >= 400 — the class of breakage unit tests cannot see (a CSP once kept
 * the template editor's PDF preview blank for days while every check was green).
 *
 * Runs in CI (`.github/workflows/e2e.yml`) against an empty H2 database; locally against any
 * running instance via E2E_BASE_URL. It creates its own customer and draft (and the company data,
 * if none exist) and deletes all of them again.
 */

// One worker for this file: beforeAll/afterAll share one customer and one draft.
test.describe.configure({ mode: 'serial' })

const MARKER = `E2E-${Date.now()}`
let customerId
let draftId
let equipmentId
/** Set only when this run created the company data; then afterAll deletes them again. */
let createdOwnerId

/** Write requests need the app's own Origin (CSRF protection). */
function originHeader() {
  return { Origin: new URL(test.info().project.use.baseURL).origin }
}

/** Collects everything that must never happen while using the app. */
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

test.beforeAll(async ({ request }) => {
  const headers = originHeader()
  const owner = await request.get('/api/owners/primary')
  if (!owner.ok() || !(await owner.text()).trim()) {
    const created = await request.post('/api/owners', {
      headers,
      data: {
        firstName: 'E2E', lastName: 'Smoke', companyName: 'E2E Smoke GmbH', companyType: 'GmbH',
        postalCode: '12345', city: 'Teststadt', street: 'Testweg', houseNumber: 1, phone: '0',
        email: 'e2e@example.invalid', url: '', taxId: 'DE000000000', iban: 'DE02120300000000202051',
        isSmallBusiness: false
      }
    })
    expect(created.ok(), 'creating the company data failed').toBeTruthy()
    createdOwnerId = (await created.json()).id
  }
  const customer = await request.post('/api/customers', {
    headers,
    data: {
      firstName: MARKER, lastName: 'Kunde', postalCode: '12345', city: 'Teststadt', street: 'Testweg',
      houseNumber: 1, phone: '', email: '', taxId: '', note: '', buyerReference: ''
    }
  })
  expect(customer.ok(), 'creating the test customer failed').toBeTruthy()
  customerId = (await customer.json()).id
  const today = new Date().toISOString().slice(0, 10)
  const draft = await request.post('/api/invoices', {
    headers,
    data: {
      customerId, invoiceDate: today, dueDate: today, workStartDate: today, taxRate: 19, documentTypeId: 1,
      items: [{ itemType: 'service', itemName: 'E2E Beratung', unit: 'Std', quantity: 1, unitPrice: 100, taxRate: 19 }]
    }
  })
  expect(draft.ok(), 'creating the test draft failed').toBeTruthy()
  draftId = (await draft.json()).id
  const equipment = await request.post('/api/equipment', {
    headers,
    data: { name: `${MARKER} Gerät`, purchaseValue: 1000, acquisitionDate: today, expectedLifetimeMonths: 60, monthlyOperatingCost: 0 }
  })
  expect(equipment.ok(), 'creating the test equipment failed').toBeTruthy()
  equipmentId = (await equipment.json()).id
})

test.afterAll(async ({ request }) => {
  const headers = originHeader()
  if (draftId) await request.delete(`/api/invoices/${draftId}`, { headers })
  if (equipmentId) await request.delete(`/api/equipment/${equipmentId}`, { headers })
  if (customerId) await request.delete(`/api/customers/${customerId}`, { headers })
  // Never leave made-up company data (tax id, IBAN) behind: they would appear on real invoices.
  if (createdOwnerId) {
    const deleted = await request.delete(`/api/owners/${createdOwnerId}`, { headers })
    expect(deleted.ok(), 'deleting the test company data failed').toBeTruthy()
  }
})

test('the main screens load without errors', async ({ page }) => {
  const problems = watch(page)
  for (const [path, heading] of [
    ['/', 'Dashboard'],
    ['/invoices', 'Rechnungsverwaltung'],
    ['/customers', 'Kundenverwaltung'],
    ['/articles-services', 'Artikel & Leistungen'],
    ['/templates', 'Dokumentvorlagen'],
    ['/settings', 'Einstellungen']
  ]) {
    await page.goto(path)
    await expect(page.getByRole('heading', { name: heading, level: 1 }).first(), path).toBeVisible()
    await page.waitForLoadState('networkidle')
  }
  expect(problems).toEqual([])
})

test('the settings overview groups app links and keeps the language bookmark working', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/settings')
  await page.getByTestId('settings-group-app').click()
  const app = page.getByRole('dialog')
  await expect(app.getByRole('heading', { name: 'App & Hilfe' })).toBeVisible()
  await expect(app.getByTestId('settings-card-updates')).toHaveAttribute('href', '/settings/updates')
  await expect(app.getByTestId('settings-card-help')).toHaveAttribute('href', '/settings/help')
  await expect(page.getByTestId('settings-card-account')).toHaveCount(0)
  await expect(page.getByTestId('settings-card-team')).toHaveCount(0)
  await expect(page.getByText('Demnächst verfügbar')).toHaveCount(0)
  await app.getByTestId('settings-card-language').click()
  await expect(page).toHaveURL(/\/settings\/language$/)
  await page.reload()
  await expect(page.getByTestId('language-de')).toBeChecked()
  await expect(page.getByTestId('language-en')).toBeEnabled()
  await page.getByTestId('settings-back').click()
  await expect(page).toHaveURL(/\/settings$/)
  await expect(page.getByTestId('settings-group-app')).toBeVisible()
  expect(problems).toEqual([])
})

test('the same settings group is a desktop dialog and a mobile page', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/settings')
  const cards = page.locator('.settings-card')
  await expect(cards).toHaveCount(6)
  const sizes = await cards.evaluateAll(links => links.map(link => [link.offsetWidth, link.offsetHeight]))
  expect(new Set(sizes.map(size => size[1])).size).toBe(1)
  expect(Math.max(...sizes.map(size => size[0])) - Math.min(...sizes.map(size => size[0]))).toBeLessThanOrEqual(1)
  const documents = page.getByTestId('settings-group-documents')
  await documents.click()
  await expect(page.getByRole('dialog', { name: 'Dokumentvorlagen' })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page).toHaveURL(/\/settings$/)
  await expect(documents).toBeFocused()
  await documents.click()
  await page.setViewportSize({ width: 390, height: 844 })
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(page.getByRole('heading', { name: 'Dokumentvorlagen' })).toBeVisible()
  await page.getByTestId('settings-back').click()
  for (const id of ['company', 'documents', 'recurring', 'mail', 'data', 'app']) {
    await page.getByTestId('settings-group-' + id).click()
    await expect(page).toHaveURL(new RegExp('/settings/group/' + id + '$'))
    await expect(page.getByTestId('settings-menu')).toBeVisible()
    await expect(page.getByRole('dialog')).toHaveCount(0)
    await page.goBack()
  }
  await page.goto('/settings/group/documents')
  await page.getByTestId('settings-card-numbers').click()
  await expect(page.getByTestId('prefix-1')).toBeVisible()
  await page.goBack()
  await expect(page.getByTestId('settings-card-numbers')).toBeVisible()
  expect(problems).toEqual([])
})

test('settings shortcuts open the requested form or section', async ({ page }) => {
  const problems = watch(page)
  for (const [group, area, selector] of [
    ['company', 'tax', '#owner-taxId'], ['company', 'bank', '#owner-iban'],
    ['data', 'companyExport', '#company-export'], ['data', 'companyImport', '#company-import'],
    ['mail', 'mailTemplates', '#mail-templates']
  ]) {
    await page.goto('/settings/group/' + group)
    await page.getByTestId('settings-card-' + area).click()
    await expect(page.locator(selector)).toBeFocused()
    await expect(page.locator(selector)).toBeInViewport()
  }
  await page.goto('/settings/group/recurring')
  await page.getByTestId('settings-card-newPlan').click()
  await expect(page.getByTestId('recurring-plan')).toBeVisible()
  expect(problems).toEqual([])
})

test('the settings cards lead to their pages and back', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/settings')
  await page.getByTestId('settings-group-company').click()
  await page.getByTestId('settings-card-owners').click()
  await expect(page).toHaveURL(/\/owners$/)
  await expect(page.getByRole('heading', { name: 'Firmendaten', level: 1 })).toBeVisible()
  await page.getByTestId('settings-back').click()
  await expect(page).toHaveURL(/\/settings$/)
  await page.getByTestId('settings-group-data').click()
  await page.getByTestId('settings-card-export').click()
  await expect(page).toHaveURL(/\/settings\/export$/)
  await expect(page.getByRole('heading', { name: 'Daten & Export', level: 1 })).toBeVisible()
  await expect(page.getByTestId('export-button')).toBeVisible()
  await page.getByTestId('settings-back').click()
  await expect(page).toHaveURL(/\/settings$/)
  // the mail settings: accounts and templates of the mails to customers
  await page.getByTestId('settings-group-mail').click()
  await page.getByTestId('settings-card-mail').click()
  await expect(page).toHaveURL(/\/settings\/mail$/)
  await expect(page.getByRole('heading', { name: 'Mail-Einstellungen', level: 1 })).toBeVisible()
  await expect(page.getByTestId('mail-account-form')).toBeVisible()
  await expect(page.getByTestId('mail-template-form')).toBeVisible()
  await page.getByTestId('settings-back').click()
  await page.getByTestId('settings-group-documents').click()
  await page.getByTestId('settings-card-snippets').click()
  await expect(page).toHaveURL(/\/settings\/snippets$/)
  await expect(page.getByTestId('snippet-settings')).toBeVisible()
  await page.getByTestId('settings-back').click()
  // the dunning defaults (#70): one card per stage
  await page.getByTestId('settings-group-documents').click()
  await page.getByTestId('settings-card-reminders').click()
  await expect(page).toHaveURL(/\/settings\/reminders$/)
  await expect(page.getByRole('heading', { name: 'Mahnungen', level: 1 })).toBeVisible()
  await expect(page.getByTestId('dunning-settings-2')).toBeVisible()
  await page.getByTestId('settings-back').click()
  // the number ranges (#82): every type with its prefix and the next number
  await page.getByTestId('settings-group-documents').click()
  await page.getByTestId('settings-card-numbers').click()
  await expect(page).toHaveURL(/\/settings\/numbers$/)
  await expect(page.getByRole('heading', { name: 'Nummernkreise', level: 1 })).toBeVisible()
  await expect(page.getByTestId('prefix-1')).toHaveValue('RE')
  await expect(page.getByTestId('next-1')).toContainText(`RE-${new Date().getFullYear()}-`)
  await page.getByTestId('settings-back').click()
  // the recurring invoices (#71): the plans, or the hint where to set one up
  await page.getByTestId('settings-group-recurring').click()
  await page.getByTestId('settings-card-recurring').click()
  await expect(page).toHaveURL(/\/settings\/recurring$/)
  await expect(page.getByRole('heading', { name: 'Wiederkehrende Rechnungen', level: 1 })).toBeVisible()
  await expect(page.getByTestId('recurring-settings')).toBeVisible()
  await page.getByTestId('settings-back').click()
  await page.getByTestId('settings-group-documents').click()
  await page.getByTestId('settings-card-templates').click()
  await expect(page).toHaveURL(/\/templates$/)
  await page.getByTestId('settings-back').click()
  await expect(page).toHaveURL(/\/settings$/)
  // an area that does not apply here (self-hosted: no team) leads back to the overview
  await page.goto('/settings/team')
  await expect(page).toHaveURL(/\/settings$/)
  await page.waitForLoadState('networkidle')
  expect(problems).toEqual([])
})

test('the help page answers questions and lists the licences of both builds (#18)', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/settings/help')
  await page.getByTestId('faq-issue').locator('summary').click()
  await expect(page.getByTestId('faq-issue')).toContainText('Leistungsdatum')
  await expect(page.getByTestId('about-mode')).toHaveText('Self-Host')
  await page.getByTestId('about-show-licenses').click()
  // the server's list comes from the SBOM in the JAR, the interface's from the SPA build
  await expect(page.getByTestId('licenses-backend')).toContainText('org.springframework:spring-core')
  await expect(page.getByTestId('licenses-frontend')).toContainText('vue')
  expect(problems).toEqual([])
})

test('the company export is a complete ZIP with its manifest (#17, #76)', async ({ page, request }) => {
  const problems = watch(page)
  await page.goto('/settings/export')
  await expect(page.getByTestId('company-export-button')).toBeVisible()
  await expect(page.getByTestId('company-import-file')).toBeVisible()
  const response = await request.get('/api/company/export')
  expect(response.status()).toBe(200)
  const zip = await response.body()
  // a complete archive ends with its end-of-central-directory record and names its manifest
  expect(zip.subarray(zip.length - 22, zip.length - 18).toString('hex')).toBe('504b0506')
  expect(zip.includes(Buffer.from('manifest.json'))).toBe(true)
  expect(problems).toEqual([])
})

test('the equipment amortisation opens the usage dialog', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/articles-services')
  await page.getByRole('button', { name: 'Ausstattung', exact: true }).click()
  const row = page.locator('tbody tr', { hasText: MARKER })
  await expect(row).toBeVisible()
  await expect(row.locator('.amort-cell')).toContainText('0 %')

  const usage = page.waitForResponse(r => new URL(r.url()).pathname === `/api/equipment/${equipmentId}/usage`)
  await row.locator('.amort-cell').click()
  expect((await usage).status()).toBe(200)
  const dialog = page.getByRole('dialog', { name: `Einsätze: ${MARKER} Gerät` })
  await expect(dialog).toBeVisible()
  await expect(dialog).toContainText('Keine Einsätze gefunden')
  await page.keyboard.press('Escape')
  await expect(dialog).toBeHidden()
  expect(problems).toEqual([])
})

test('the template editor shows its PDF preview (blob: frame allowed by the CSP)', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/templates')
  await page.getByRole('button', { name: 'Bearbeiten' }).first().click()

  const preview = page.waitForResponse(r => new URL(r.url()).pathname === '/api/templates/preview')
  await page.getByRole('button', { name: 'PDF-Vorschau' }).first().click()
  expect((await preview).status()).toBe(200)

  const frame = page.locator('iframe.pdf-frame')
  await expect(frame).toBeAttached()
  expect(await frame.getAttribute('src')).toMatch(/^blob:/)
  // A blocked frame shows up as a console error ("violates the following Content Security Policy").
  await page.waitForTimeout(1000)
  expect(problems).toEqual([])
})

test('a document opens from the list and the customer is searched in the document form', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/invoices')
  await page.getByPlaceholder('Suchen...').fill(MARKER)
  const row = page.locator('tbody tr', { hasText: MARKER })
  await expect(row).toHaveCount(1)
  await row.click()
  await expect(page.getByRole('dialog').or(page.locator('.modal-backdrop')).first()).toBeVisible()

  // The action bar of the view: the next step is the one primary button, the rare and
  // destructive actions sit behind "Mehr", after the DOCX / ODT downloads.
  const bar = page.locator('.modal-footer .action-bar')
  await expect(bar.locator('.btn-primary')).toHaveText(['Ausstellen'])
  // The lifecycle strip is captioned and holds the step; "PDF" is not part of it.
  const strip = bar.getByRole('group', { name: 'Nächster Schritt:' })
  await expect(strip.getByRole('button')).toHaveText(['Ausstellen'])
  await bar.getByRole('button', { name: 'Mehr' }).click()
  await expect(page.getByRole('menuitem')).toHaveText(['Als Word-Datei (DOCX)', 'Als LibreOffice-Datei (ODT)', 'Als Serie einrichten', 'Löschen'])
  await page.keyboard.press('Escape')
  await expect(page.getByRole('menu')).toHaveCount(0)
  await expect(bar.getByRole('button', { name: 'Mehr' })).toBeFocused()

  // "Per E-Mail" opens the send dialog: without a mail account it links to the settings,
  // with one it shows the form (an instance used for local runs may have one).
  await bar.getByRole('button', { name: 'Per E-Mail' }).click()
  const sendDialog = page.getByTestId('send-mail')
  await expect(sendDialog).toBeVisible()
  await expect(sendDialog.getByTestId('no-account').or(sendDialog.locator('.send-form'))).toBeVisible()
  await sendDialog.getByRole('button', { name: /Schließen|Abbrechen/ }).click()
  await expect(sendDialog).toHaveCount(0)

  await page.keyboard.press('Escape')
  await page.goto('/invoices')

  await page.getByRole('button', { name: 'Neue Rechnung' }).click()
  const picker = page.getByTestId('customer-picker-input')
  await picker.click()
  await picker.fill(MARKER)
  const option = page.getByRole('option', { name: new RegExp(MARKER) })
  await expect(option).toBeVisible()
  // Click the option: Enter would pick the highlighted entry, which is still a stale one while the
  // filtered list loads, as soon as the database holds more than one customer.
  await option.click()
  await expect(picker).toHaveValue(`${MARKER} Kunde`)
  expect(problems).toEqual([])
})

test('a snippet copies the current document values into notes and nested lines', async ({ page }) => {
  const problems = watch(page)
  const name = `${MARKER} Text`
  await page.goto('/settings/snippets')
  await page.getByRole('button', { name: 'Neuer Textbaustein' }).click()
  const settings = page.getByTestId('snippet-settings')
  await settings.locator('#snippet-name').fill(name)
  const body = settings.getByRole('textbox', { name: 'Text', exact: true })
  await body.fill('Für {{typo}}')
  for (const label of ['Dokumentnotizen', 'Positionsbeschreibungen', 'Freitextpositionen']) {
    await settings.getByLabel(label).check()
  }
  await settings.getByRole('button', { name: 'Speichern' }).click()
  await expect(page.getByTestId('toast').first()).toContainText('typo')
  await body.fill('Für {{kunde}}')
  const created = page.waitForResponse(r => r.url().endsWith('/api/snippets') && r.request().method() === 'POST')
  await settings.getByRole('button', { name: 'Speichern' }).click()
  let snippetId = (await (await created).json()).id
  try {
    await page.goto(`/invoices?type=invoice&view=${draftId}`)
    await page.locator('.modal-footer .action-bar').getByRole('button', { name: 'Bearbeiten' }).click()
    await expect(page.getByTestId('customer-picker-input')).toHaveValue(`${MARKER} Kunde`)
    const insert = async field => {
      await page.getByTestId(`snippet-${field}`).click()
      await page.getByRole('dialog', { name: 'Textbaustein einfügen' }).getByRole('button', { name: new RegExp(name) }).click()
    }
    const notes = page.locator('.document-notes-input')
    await notes.fill('A -- Z')
    await notes.evaluate(el => el.setSelectionRange(2, 4))
    await insert('documentNotes')
    const text = `Für ${MARKER} Kunde`
    await expect(notes).toHaveValue(`A ${text} Z`)
    await expect(notes).toBeFocused()
    await insert('lineDescription')
    await expect(page.locator('.row-textarea')).toHaveValue(text)
    await page.getByRole('button', { name: '+ Unterposition', exact: true }).click()
    await page.getByRole('button', { name: 'Freitext', exact: true }).click()
    await page.getByRole('button', { name: '+ Freie Unterposition' }).click()
    await insert('freeText')
    const saved = page.waitForResponse(r => r.url().endsWith(`/api/invoices/${draftId}`) && r.request().method() === 'PUT')
    await page.locator('[data-tour="doc-save"]').click()
    const result = await (await saved).json()
    expect(result.notes).toBe(`A ${text} Z`)
    expect(result.items[0].itemDescription).toBe(text)
    expect(result.items[0].children[0].itemDescription).toBe(text)

    await page.goto('/settings/snippets')
    const entry = settings.getByRole('listitem').filter({ hasText: name })
    await entry.getByRole('button', { name: 'Bearbeiten' }).click()
    await body.fill('Geändert')
    await settings.getByRole('button', { name: 'Speichern' }).click()
    await expect(entry).toContainText('Geändert')
    await entry.getByRole('button', { name: 'Löschen' }).click()
    await page.getByTestId('confirm-ok').click()
    await expect(entry).toHaveCount(0)
    snippetId = null
    const unchanged = await page.request.get(`/api/invoices/${draftId}`)
    expect((await unchanged.json()).notes).toBe(`A ${text} Z`)
    expect(problems).toEqual([])
  } finally {
    if (snippetId) await page.request.delete(`/api/snippets/${snippetId}`, { headers: originHeader() })
  }
})

test('a service package is built in the catalog and inserted as ordinary lines (#143)', async ({ page }) => {
  const problems = watch(page)
  const headers = originHeader()
  const articleName = `${MARKER} Wasserhahn`
  const name = `${MARKER} Hahn tauschen`
  const article = await page.request.post('/api/articles', {
    headers,
    data: { name: articleName, purchasePrice: 40, salesPrice: 89.9, unit: 'Stk', description: '', taxRate: 19 }
  })
  expect(article.ok(), 'creating the test article failed').toBeTruthy()
  const articleId = (await article.json()).id
  let packageId = null
  try {
    await page.goto('/articles-services?tab=packages')
    await page.locator('[data-tour="catalog-new"]').click()
    const dialog = page.getByTestId('package-modal')
    await dialog.getByTestId('package-name').fill(name)
    await dialog.getByTestId('package-line-entry').selectOption({ label: articleName })
    await dialog.getByTestId('package-line-quantity').fill('2')
    await dialog.getByTestId('package-add-sub').click()
    await dialog.getByRole('textbox', { name: 'Hinweis' }).fill('inkl. Dichtung')
    const created = page.waitForResponse(r => r.url().endsWith('/api/service-packages') && r.request().method() === 'POST')
    await dialog.getByTestId('package-save').click()
    packageId = (await (await created).json()).id
    await expect(page.getByTestId('package-row').filter({ hasText: name })).toContainText('179,80')

    await page.goto(`/invoices?type=invoice&view=${draftId}`)
    await page.locator('.modal-footer .action-bar').getByRole('button', { name: 'Bearbeiten' }).click()
    await page.getByTestId('package-open').click()
    await page.getByRole('dialog', { name: 'Leistungspaket einfügen' }).getByTestId('package-take').filter({ hasText: name }).click()
    const saved = page.waitForResponse(r => r.url().endsWith(`/api/invoices/${draftId}`) && r.request().method() === 'PUT')
    await page.locator('[data-tour="doc-save"]').click()
    const line = (await (await saved).json()).items.find(item => item.itemName === articleName)
    expect(line).toMatchObject({ itemType: 'article', itemId: articleId, quantity: 2, unitPrice: 89.9 })
    expect(line.children.map(child => child.itemName)).toEqual(['inkl. Dichtung'])

    await page.request.delete(`/api/service-packages/${packageId}`, { headers })
    packageId = null
    const kept = await (await page.request.get(`/api/invoices/${draftId}`)).json()
    expect(kept.items.some(item => item.itemName === articleName), 'the document keeps the lines').toBeTruthy()
    expect(problems).toEqual([])
  } finally {
    if (packageId) await page.request.delete(`/api/service-packages/${packageId}`, { headers })
    // the draft's lines are copies without a foreign key, so the article can go
    await page.request.delete(`/api/articles/${articleId}`, { headers })
  }
})
