import { test, expect } from '@playwright/test'

/**
 * The core write flows of the built product in a real browser (#24, threat model G11): a customer
 * and an invoice created through the forms, issued, paid in two parts, sent by mail, cancelled by
 * a credit note and exported for GoBD; an invoice paid with "Bezahlt" in the list and undone (#72);
 * an invoice set up as a series and deleted again (#71); an overdue invoice reminded from its view (#70);
 * an offer created, accepted, found through search and converted to a draft. Like `smoke.spec.js` every
 * step fails on a console error, an uncaught exception or an /api response >= 400.
 *
 * Issued documents are retained by design (GoBD): run this against the empty CI database or a
 * throwaway instance, never against real data. The mail step needs a Mailpit
 * (`E2E_MAILPIT_URL`, SMTP on `E2E_SMTP_PORT`, see e2e/README.md) and is skipped without one.
 */

test.describe.configure({ mode: 'serial' })

const STAMP = Date.now()
const MARKER = `Ablauf${STAMP}`
const YEAR = new Date().getFullYear()
const TODAY = new Date().toISOString().slice(0, 10)
const MAILPIT = process.env.E2E_MAILPIT_URL
const SMTP_PORT = Number(process.env.E2E_SMTP_PORT || 1025)

/** Set only when this run created the company data; then afterAll deletes them again. */
let createdOwnerId
let serviceId
let mailAccountId
let snippetId
/** The number the invoice got when it was issued, e.g. RE-2026-001. */
let invoiceNumber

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
  // The app asks with its own dialog (answer()); a browser confirm() left elsewhere is answered with
  // yes, except the offer to copy a cancelled invoice as a new draft (that would leave a draft behind).
  page.on('dialog', dialog =>
    dialog.message().includes('Kopie der Rechnung') ? dialog.dismiss() : dialog.accept()
  )
  return problems
}

/** Answers the app's confirmation dialog (`ConfirmHost.vue`, #84). */
async function answer(page, yes) {
  const dialog = page.getByTestId('confirm-dialog')
  await expect(dialog).toBeVisible()
  await dialog.getByTestId(yes ? 'confirm-ok' : 'confirm-cancel').click()
  await expect(dialog).toHaveCount(0)
}

test.beforeAll(async ({ request }) => {
  const headers = originHeader()
  const owner = await request.get('/api/owners/primary')
  if (!owner.ok() || !(await owner.text()).trim()) {
    const created = await request.post('/api/owners', {
      headers,
      data: {
        firstName: 'E2E', lastName: 'Ablauf', companyName: 'E2E Ablauf GmbH', companyType: 'GmbH',
        postalCode: '12345', city: 'Teststadt', street: 'Testweg', houseNumber: 1, phone: '0',
        email: 'e2e@example.invalid', url: '', taxId: 'DE000000000', iban: 'DE02120300000000202051',
        isSmallBusiness: false
      }
    })
    expect(created.ok(), 'creating the company data failed').toBeTruthy()
    createdOwnerId = (await created.json()).id
  }
  // The catalog entry the forms pick; the forms themselves are what is tested.
  const service = await request.post('/api/services', {
    headers,
    data: { name: `${MARKER} Beratung`, description: 'E2E', hourlyRate: 100, unit: 'Std', taxRate: 19 }
  })
  expect(service.ok(), 'creating the catalog service failed').toBeTruthy()
  serviceId = (await service.json()).id
})

test.afterAll(async ({ request }) => {
  const headers = originHeader()
  if (snippetId) await request.delete(`/api/snippets/${snippetId}`, { headers })
  if (mailAccountId) await request.delete(`/api/mail/accounts/${mailAccountId}`, { headers })
  if (serviceId) await request.delete(`/api/services/${serviceId}`, { headers })
  // Never leave made-up company data (tax id, IBAN) behind: they would appear on real invoices.
  if (createdOwnerId) {
    const deleted = await request.delete(`/api/owners/${createdOwnerId}`, { headers })
    expect(deleted.ok(), 'deleting the test company data failed').toBeTruthy()
  }
})

/** Fills the document form: the test customer, the service date and one line of the service. */
async function fillDocumentForm(page) {
  const form = page.locator('.document-modal')
  const picker = form.getByTestId('customer-picker-input')
  await picker.click()
  await picker.fill(MARKER)
  await page.getByRole('option', { name: new RegExp(MARKER) }).click()
  await form.locator('.form-group', { hasText: 'Leistungsdatum' }).locator('input[type="date"]').fill(TODAY)
  await form.getByRole('button', { name: 'Leistungen', exact: true }).click()
  const select = form.locator('.item-selector select')
  await select.selectOption(await select.locator('option', { hasText: MARKER }).getAttribute('value'))
  await form.getByRole('button', { name: 'Hinzufügen' }).click()
  await expect(form.locator('.items-tree')).toHaveCount(1)
  await form.getByRole('button', { name: 'Speichern', exact: true }).click()
  await expect(form).toHaveCount(0)
}

/** Opens the document of the test customer from the list of the current tab. */
async function openFromList(page) {
  await page.getByPlaceholder('Suchen...').fill(MARKER)
  const row = page.locator('tbody tr', { hasText: MARKER })
  await expect(row).toHaveCount(1)
  await row.click()
  await expect(page.locator('.modal-footer .action-bar')).toBeVisible()
}

const statusBadge = page => page.locator('.modal-panel .status-badge').first()

test('a customer and an invoice go through the whole lifecycle in the browser', async ({ page }) => {
  const problems = watch(page)

  // Customer through the customer form
  await page.goto('/customers')
  await page.getByRole('button', { name: 'Neuer Kunde' }).click()
  await page.locator('#customer-firstName').fill(MARKER)
  await page.locator('#customer-lastName').fill('Kundin')
  await page.locator('#customer-street').fill('Teststraße')
  await page.locator('#customer-houseNumber').fill('5')
  await page.locator('#customer-postalCode').fill('12345')
  await page.locator('#customer-city').fill('Teststadt')
  await page.locator('#customer-email').fill(`kundin-${STAMP}@example.invalid`)
  await page.getByRole('button', { name: 'Speichern', exact: true }).click()
  await expect(page.locator('#customer-firstName')).toHaveCount(0)

  // Invoice through the document form, saved as a draft
  await page.goto('/invoices')
  await page.getByRole('button', { name: 'Neue Rechnung' }).click()
  await fillDocumentForm(page)
  await openFromList(page)
  await expect(statusBadge(page)).toHaveText('Entwurf')

  // Issue: the number is assigned now
  const bar = page.locator('.modal-footer .action-bar')
  await bar.getByRole('button', { name: 'Ausstellen' }).click()
  await answer(page, true)
  await expect(statusBadge(page)).toHaveText('Gesendet')
  const title = await page.locator('.modal-header h2').textContent()
  invoiceNumber = title.match(/RE-\d{4}-\d{3,}/)[0]
  expect(invoiceNumber).toContain(`RE-${YEAR}-`)

  // A partial payment, then the rest (the form proposes the open amount)
  await bar.getByRole('button', { name: 'Zahlung erfassen' }).click()
  await page.locator('#payment-amount').fill('50')
  await page.locator('.payment-form').getByRole('button', { name: 'Speichern' }).click()
  await expect(statusBadge(page)).toHaveText('Teilweise bezahlt')
  await bar.getByRole('button', { name: 'Zahlung erfassen' }).click()
  await expect(page.locator('#payment-amount')).toHaveValue('69')
  await page.locator('.payment-form').getByRole('button', { name: 'Speichern' }).click()
  await expect(statusBadge(page)).toHaveText('Bezahlt')

  // Send by mail (needs Mailpit)
  if (MAILPIT) {
    const account = await page.request.post('/api/mail/accounts', {
      headers: originHeader(),
      data: { name: `${MARKER} Konto`, host: '127.0.0.1', port: SMTP_PORT, security: 'NONE', fromAddress: 'rechnung@example.invalid' }
    })
    expect(account.ok(), 'creating the mail account failed').toBeTruthy()
    mailAccountId = (await account.json()).id
    await bar.getByRole('button', { name: 'Per E-Mail' }).click()
    const dialog = page.getByTestId('send-mail')
    await expect(dialog.locator('#send-subject')).toContainText(invoiceNumber)
    await dialog.locator('#send-account').selectOption({ label: `${MARKER} Konto – rechnung@example.invalid` })
    const snippet = await page.request.post('/api/snippets', {
      headers: originHeader(), data: { name: MARKER, text: 'Beleg {{rechnungsnummer}} für {{kunde}}', mail: true }
    })
    expect(snippet.ok()).toBeTruthy()
    snippetId = (await snippet.json()).id
    const body = dialog.locator('#send-text')
    await body.fill('Hallo !')
    await body.press('ArrowLeft')
    await dialog.getByTestId('snippet-mail').click()
    await page.getByRole('dialog', { name: 'Textbaustein einfügen' }).getByRole('button', { name: new RegExp(MARKER) }).click()
    await expect(body.locator('.var-chip')).toHaveCount(2)
    await dialog.getByTestId('send-button').click()
    await expect(page.getByTestId('mail-notice')).toHaveText(`An kundin-${STAMP}@example.invalid gesendet.`)
    const search = await page.request.get(`${MAILPIT}/api/v1/search?query=${encodeURIComponent(invoiceNumber)}`)
    const found = await search.json()
    expect(found.messages.length, 'the mail reached Mailpit').toBe(1)
    const message = await page.request.get(`${MAILPIT}/api/v1/message/${found.messages[0].ID}`)
    expect((await message.json()).Text).toContain(`Hallo Beleg ${invoiceNumber} für ${MARKER} Kundin!`)
    expect(found.messages[0].Attachments, 'with the PDF attached').toBe(1)
  }

  // Cancel: a credit note with its own number
  await bar.getByRole('button', { name: 'Mehr' }).click()
  await page.getByRole('menuitem', { name: 'Stornieren' }).click()
  await answer(page, true)
  await answer(page, false) // no copy as a new draft
  await expect(statusBadge(page)).toHaveText('Storniert')
  await expect(page.locator('.modal-panel')).toContainText(`ST-${YEAR}-`)
  await page.keyboard.press('Escape')

  // GoBD export of this year: a complete ZIP (end of central directory present)
  await page.goto('/settings/export')
  await page.getByTestId('export-from').fill(`${YEAR}-01-01`)
  await page.getByTestId('export-to').fill(`${YEAR}-12-31`)
  const downloading = page.waitForEvent('download')
  await page.getByTestId('export-button').click()
  const download = await downloading
  const zip = Buffer.concat(await streamChunks(await download.createReadStream()))
  const eocd = zip.lastIndexOf(Buffer.from([0x50, 0x4b, 0x05, 0x06]))
  expect(eocd, 'the ZIP has its end of central directory').toBeGreaterThan(zip.length - 200)
  expect(zip.includes(Buffer.from('index.xml')), 'with the GDPdU description').toBe(true)
  expect(zip.includes(Buffer.from(invoiceNumber)), 'with the invoice').toBe(true)

  expect(problems).toEqual([])
})

test('an open invoice is paid with one click in the list and undone (#72)', async ({ page }) => {
  const problems = watch(page)
  const headers = originHeader()
  const customer = await page.request.post('/api/customers', {
    headers,
    data: { firstName: `Bezahlt${STAMP}`, lastName: 'Schnell', postalCode: '12345', city: 'Teststadt', street: 'Weg', houseNumber: 1 }
  })
  expect(customer.ok(), 'creating the customer failed').toBeTruthy()
  const draft = await page.request.post('/api/invoices', {
    headers,
    data: {
      customerId: (await customer.json()).id, documentTypeId: 1, invoiceDate: TODAY, dueDate: TODAY,
      workStartDate: TODAY, taxRate: 19,
      items: [{ itemType: 'service', itemName: `${MARKER} Pauschale`, quantity: 1, unit: 'Stk', unitPrice: 100, taxRate: 19, children: [] }]
    }
  })
  expect(draft.ok(), 'creating the invoice failed').toBeTruthy()
  const id = (await draft.json()).id
  const issued = await page.request.patch(`/api/invoices/${id}/status`, { headers, data: { documentStatusId: 2 } })
  expect(issued.ok(), 'issuing the invoice failed').toBeTruthy()
  const number = (await issued.json()).invoiceNumber

  await page.goto('/invoices?type=invoice')
  const row = page.locator('tbody tr', { hasText: number })
  await row.getByTestId('quick-pay').click()
  await expect(page.getByTestId('toast').first()).toContainText(`${number}: 119,00 € als bezahlt erfasst`)
  await expect(row.locator('.status')).toHaveText('Bezahlt')
  await expect(page.locator('.modal-backdrop'), 'the click does not open the document').toHaveCount(0)

  await page.getByTestId('toast-action').first().click()
  await expect(page.getByTestId('toast').last()).toContainText(`${number}: Zahlung storniert`)
  await expect(row.locator('.status')).toHaveText('Gesendet')
  await expect(row.getByTestId('quick-pay')).toBeVisible()
  expect(problems).toEqual([])
})

test('an invoice is set up as a series, shown in the settings and deleted again (#71)', async ({ page }) => {
  const problems = watch(page)
  const headers = originHeader()
  const customer = await page.request.post('/api/customers', {
    headers,
    data: { firstName: `Serie${STAMP}`, lastName: 'Abo', postalCode: '12345', city: 'Teststadt', street: 'Weg', houseNumber: 1 }
  })
  expect(customer.ok(), 'creating the customer failed').toBeTruthy()
  const draft = await page.request.post('/api/invoices', {
    headers,
    data: {
      customerId: (await customer.json()).id, documentTypeId: 1, invoiceDate: TODAY, taxRate: 19,
      items: [{ itemType: 'custom', itemName: 'Wartung {{leistungszeitraum}}', quantity: 1, unit: 'Stk', unitPrice: 50, taxRate: 19, children: [] }]
    }
  })
  expect(draft.ok(), 'creating the invoice failed').toBeTruthy()

  await page.goto(`/invoices?type=invoice&view=${(await draft.json()).id}`)
  const bar = page.locator('.modal-footer .action-bar')
  await bar.getByRole('button', { name: 'Mehr' }).click()
  await page.getByRole('menuitem', { name: 'Als Serie einrichten' }).click()
  const dialog = page.getByTestId('recurring-plan')
  await dialog.getByTestId('recurring-interval').selectOption('3')
  await dialog.getByTestId('recurring-save').click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByTestId('toast').first()).toContainText('Serie eingerichtet')
  await page.keyboard.press('Escape')

  await page.goto('/settings/recurring')
  const row = page.getByTestId('recurring-row').filter({ hasText: `Serie${STAMP}` })
  await expect(row).toContainText('vierteljährlich')
  await row.getByTestId('recurring-delete').click()
  await answer(page, true)
  await expect(row).toHaveCount(0)
  expect(problems).toEqual([])
})

/** `YYYY-MM-DD` of a day relative to today. */
function day(offset) {
  return new Date(Date.now() + offset * 86_400_000).toISOString().slice(0, 10)
}

test('an overdue invoice gets a payment reminder from the document view (#70)', async ({ page }) => {
  const problems = watch(page)
  const headers = originHeader()
  const customer = await page.request.post('/api/customers', {
    headers,
    data: { firstName: `Mahnung${STAMP}`, lastName: 'Spät', postalCode: '12345', city: 'Teststadt', street: 'Weg', houseNumber: 1 }
  })
  expect(customer.ok(), 'creating the customer failed').toBeTruthy()
  const customerId = (await customer.json()).id
  /** Issues an invoice that has been overdue for two weeks and returns its number. */
  async function issueOverdue() {
    const draft = await page.request.post('/api/invoices', {
      headers,
      data: {
        customerId, documentTypeId: 1, invoiceDate: day(-30), dueDate: day(-14),
        workStartDate: day(-30), taxRate: 19,
        items: [{ itemType: 'service', itemName: `${MARKER} Pauschale`, quantity: 1, unit: 'Stk', unitPrice: 100, taxRate: 19, children: [] }]
      }
    })
    expect(draft.ok(), 'creating the invoice failed').toBeTruthy()
    const id = (await draft.json()).id
    const issued = await page.request.patch(`/api/invoices/${id}/status`, { headers, data: { documentStatusId: 2 } })
    expect(issued.ok(), 'issuing the invoice failed').toBeTruthy()
    return (await issued.json()).invoiceNumber
  }
  const number = await issueOverdue()
  // never reminded: stays on the suggestion list and shows that the list has finished loading
  const control = await issueOverdue()

  // the suggestion list: overdue and never reminded
  // year=all as on the dashboard: an invoice from December is still due in January
  await page.goto('/invoices?type=invoice&year=all&filter=dunningDue')
  const row = page.locator('tbody tr', { hasText: number })
  await expect(row).toHaveCount(1)
  await row.click()
  const section = page.getByTestId('dunning-section')
  await section.getByTestId('dunning-open-create').click()
  await expect(page.getByTestId('dunning-stage')).toHaveValue('0')
  await page.getByTestId('dunning-create').click()
  // the new reminder goes straight on to the mail dialog; it is only sent from there
  const mail = page.getByTestId('send-mail')
  await expect(mail).toBeVisible()
  await mail.getByRole('button', { name: /Abbrechen|Schließen/ }).click()
  await expect(section.getByTestId('dunning-row-0')).toContainText('Noch nicht versendet')

  const download = page.waitForEvent('download')
  await section.getByTestId('dunning-row-0').getByRole('button', { name: 'PDF' }).click()
  const fileName = (await download).suggestedFilename()
  expect(fileName.startsWith(`Zahlungserinnerung_${number}_`), fileName).toBe(true)
  expect(fileName.slice(`Zahlungserinnerung_${number}_`.length)).toMatch(/^\d{4}-\d{2}-\d{2}\.pdf$/)
  await page.getByRole('button', { name: 'Schließen', exact: true }).last().click()

  // its deadline is running: no longer suggested, but the list shows the stage
  await page.goto('/invoices?type=invoice&year=all&filter=dunningDue')
  await expect(page.locator('tbody tr', { hasText: control })).toHaveCount(1)
  await expect(page.locator('tbody tr', { hasText: number })).toHaveCount(0)
  await page.goto('/invoices?type=invoice&year=all&filter=overdue')
  await expect(page.locator('tbody tr', { hasText: number }).getByTestId('dunning-badge')).toHaveText('Zahlungserinnerung')
  expect(problems).toEqual([])
})

test('an accepted offer opens from search and converts to an invoice draft', async ({ page }) => {
  const problems = watch(page)
  await page.goto('/invoices')
  await page.getByRole('button', { name: 'Angebote' }).first().click()
  await page.getByRole('button', { name: 'Neues Angebot' }).click()
  await fillDocumentForm(page)
  await openFromList(page)
  await expect(statusBadge(page)).toHaveText('Entwurf')

  const strip = page.locator('.modal-footer .action-bar').getByRole('group', { name: 'Status setzen auf:' })
  await strip.getByRole('button', { name: 'Angenommen' }).click()
  await expect(statusBadge(page)).toHaveText('Angenommen')

  // Find the customer with the global shortcut, then the offer in the full results.
  await page.keyboard.press('Escape')
  await page.keyboard.press('Control+k')
  const search = page.getByPlaceholder('Suche...', { exact: true })
  await expect(search).toBeFocused()
  await search.fill(MARKER)
  await expect(page.locator('.spotlight-results')).toContainText(`${MARKER} Kundin`)
  await search.press('ArrowDown')
  await search.press('Enter')
  await expect(page).toHaveURL(/\/customers\/\d+$/)
  await expect(search).toBeHidden()

  await page.goto('/search')
  await page.getByPlaceholder('Suchbegriff eingeben...').fill(MARKER)
  const offers = page.getByRole('region', { name: 'Suchergebnisse Angebote' })
  await offers.getByRole('row').filter({ hasText: MARKER }).press('Enter')
  await expect(statusBadge(page)).toHaveText('Angenommen')
  await page.getByRole('button', { name: 'In Rechnung', exact: true }).click()
  // one server step since Prüfbericht F1 / F2: POST /api/invoices/{id}/convert
  const created = page.waitForResponse(r => r.request().method() === 'POST' && /^\/api\/invoices\/\d+\/convert$/.test(new URL(r.url()).pathname))
  await page.getByRole('button', { name: 'Umwandeln', exact: true }).click()
  const draft = await (await created).json()
  expect(draft).toMatchObject({ documentTypeId: 1, documentStatusId: 1, workStartDate: TODAY })
  await expect(page.locator('tbody tr', { hasText: MARKER })).toContainText('Umgewandelt')
  expect(problems).toEqual([])
})

test('a paid percentage advance reduces the final invoice and closes the offer (#132)', async ({ page }) => {
  const problems = watch(page)
  const headers = originHeader()
  const customer = await page.request.post('/api/customers', {
    headers, data: { firstName: 'Teil', lastName: 'Auftrag', postalCode: '12345', city: 'Teststadt', street: 'Weg', houseNumber: 1 }
  })
  const offer = await page.request.post('/api/invoices', {
    headers,
    data: {
      customerId: (await customer.json()).id, documentTypeId: 2, invoiceDate: TODAY, workStartDate: TODAY, taxRate: 19,
      items: [{ itemType: 'service', itemName: 'Montage', quantity: 1, unit: 'Std', unitPrice: 100, taxRate: 19, children: [] }]
    }
  })
  const id = (await offer.json()).id
  const accepted = await page.request.patch(`/api/invoices/${id}/status`, { headers, data: { documentStatusId: 3 } })
  expect(accepted.ok()).toBeTruthy()
  await page.goto(`/invoices?type=offer&view=${id}`)
  const click = name => page.getByRole('button', { name, exact: true }).click()
  const issueAndPay = async amount => {
    await click('Entwurf erstellen')
    await click('Ausstellen')
    await answer(page, true)
    await click('Zahlung erfassen')
    await expect(page.locator('#payment-amount')).toHaveValue(amount)
    await page.locator('.payment-form').getByRole('button', { name: 'Speichern' }).click()
    await expect(statusBadge(page)).toHaveText('Bezahlt')
    await click('Zur Abrechnung im Angebot')
  }
  await click('In Etappen abrechnen')
  await page.getByTestId('billing-amount').fill('20')
  await issueAndPay('23.8')
  await expect(page.locator('.billing')).toContainText('Abschlagsrechnung')
  await click('In Etappen abrechnen')
  await page.getByTestId('billing-mode').selectOption('FINAL')
  await issueAndPay('95.2')
  await expect(statusBadge(page)).toHaveText('Umgewandelt')
  await expect(page.locator('.billing .stage')).toHaveCount(2)
  await expect(page.locator('.billing')).toContainText('Schlussrechnung')

  // The full net amount includes the advance exactly once, in both views.
  await page.locator('summary').filter({ hasText: 'Nachkalkulation' }).click()
  const comparison = page.getByTestId('post-calculation')
  await expect(comparison.locator('dd').nth(1)).toHaveText(/100,00\s*€/u)
  await expect(comparison.locator('dd').nth(2)).toHaveText(/^0,00\s*€/u)
  await page.goto('/')
  await click('Aufträge anzeigen')
  await page.locator('.jobs .job .row').filter({ hasText: 'Auftrag' }).first().click()
  await expect(comparison.locator('.line')).toHaveCount(1)
  await expect(comparison.locator('.line')).toContainText('Montage')
  expect(problems).toEqual([])
})

async function streamChunks(stream) {
  const chunks = []
  for await (const chunk of stream) chunks.push(chunk)
  return chunks
}
