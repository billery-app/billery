import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import type { Component } from 'vue'
import { compileStyle, parse } from 'vue/compiler-sfc'
import MailSettings from '../components/settings/MailSettings.vue'
import MailTemplateSettings from '../components/settings/MailTemplateSettings.vue'
import DunningSettings from '../components/settings/DunningSettings.vue'
import SendMailModal from '../components/documents/SendMailModal.vue'
import CreateDunningModal from '../components/documents/CreateDunningModal.vue'
import mailService from '../services/api/mailService.js'

/**
 * Characterizes how the fields of the mail and dunning forms look, wherever their rules are
 * written. Vitest drops the CSS of components, so the test loads the real stylesheets itself, in
 * the order of the app (`main.js`: shared styles first, then the scoped styles of the component),
 * and reads the computed styles. That covers specificity and order against `.modal-panel`.
 */
vi.mock('../services/api/mailService.js', () => ({
  default: { settings: vi.fn(), accounts: vi.fn(), draft: vi.fn() }
}))

const SRC = resolve(process.cwd(), 'src') // vitest runs in frontend/
const SHARED = ['styles/tokens.css', 'styles/base.css', 'styles/components.css']

const ACCOUNT = {
  id: 3, name: 'Rechnungen', host: 'smtp.firma.de', port: 587, security: 'STARTTLS', username: 'rechnung',
  hasPassword: true, fromAddress: 'rechnung@firma.de', fromName: 'Firma', isDefault: true
}
const STAGES = [0, 1, 2].map(stage => ({ stage, fee: 0, days: 7, text: `Text ${stage}` }))

/** Field labels: medium weight and the normal text colour, not the semibold of `.modal-panel`. */
const LABEL = { fontWeight: '500', color: 'rgb(17, 24, 39)' }

function addStyle(css: string) {
  const style = document.createElement('style')
  style.textContent = css
  document.head.append(style)
}

/** Adds the scoped styles of a component, compiled for the scope id its elements carry. */
function addComponentStyles(component: Component, file: string) {
  const id = (component as { __scopeId?: string }).__scopeId
  expect(id, `${file} has scoped styles`).toBeTruthy()
  const path = resolve(SRC, file)
  for (const block of parse(readFileSync(path, 'utf8'), { filename: path }).descriptor.styles) {
    const { code, errors } = compileStyle({ source: block.content, filename: path, id: id!, scoped: block.scoped })
    expect(errors).toEqual([])
    addStyle(code)
  }
}

async function show(component: Component, file: string, props: Record<string, unknown> = {}) {
  addComponentStyles(component, file)
  const wrapper = mount(component, {
    props,
    attachTo: document.body,
    global: { stubs: { VariableTextInput: true, 'router-link': true } }
  })
  await flushPromises()
  return wrapper
}

type Property = 'display' | 'flexDirection' | 'rowGap' | 'marginTop' | 'marginBottom' | 'fontWeight' | 'color'

/** The computed values of the named properties, for `toEqual`. */
function styles(element: Element, ...properties: Property[]) {
  const computed = getComputedStyle(element)
  return Object.fromEntries(properties.map(property => [property, computed[property]]))
}

/** Every field group is a tight column without outer margin. */
function expectGroups(root: Element, count: number) {
  const groups = [...root.querySelectorAll('.form-group')]
  expect(groups).toHaveLength(count)
  for (const group of groups) {
    expect(styles(group, 'display', 'flexDirection', 'rowGap', 'marginTop', 'marginBottom')).toEqual({
      display: 'flex', flexDirection: 'column', rowGap: '4px', marginTop: '0px', marginBottom: '0px'
    })
  }
}

/** Labels and label-like captions; `marginBottom` is what `.modal-panel` adds to a real label. */
function expectLabels(root: Element, labels: number, captions: number, marginBottom: string) {
  const found = [...root.querySelectorAll('.form-group label:not(.inline-check)')]
  expect(found).toHaveLength(labels)
  for (const label of found) {
    expect(styles(label, 'fontWeight', 'color', 'marginBottom')).toEqual({ ...LABEL, marginBottom })
  }
  const spans = [...root.querySelectorAll('.form-group .field-label')]
  expect(spans).toHaveLength(captions)
  for (const span of spans) {
    expect(styles(span, 'fontWeight', 'color', 'marginBottom')).toEqual({ ...LABEL, marginBottom: '0px' })
  }
}

enableAutoUnmount(afterEach)

beforeEach(() => {
  document.head.replaceChildren()
  document.body.replaceChildren()
  for (const file of SHARED) addStyle(readFileSync(resolve(SRC, file), 'utf8'))
  vi.mocked(mailService.settings).mockResolvedValue({
    passwordsStorable: true, restricted: false, templates: { invoice: { subject: 'Rechnung', text: 'Guten Tag' } }
  } as never)
  vi.mocked(mailService.accounts).mockResolvedValue([ACCOUNT] as never)
  vi.mocked(mailService.draft).mockResolvedValue({
    to: 'max@kunde.de', subject: 'Rechnung', text: 'Guten Tag', accounts: [ACCOUNT], needsIssue: false,
    attachmentName: 'Rechnung.pdf', xrechnungPossible: true, xrechnungMissing: []
  } as never)
})

describe('field groups of the mail and dunning forms', () => {
  it('MailSettings: the account and the template form', async () => {
    addComponentStyles(MailTemplateSettings, 'components/settings/MailTemplateSettings.vue')
    const wrapper = await show(MailSettings, 'components/settings/MailSettings.vue')
    ;(wrapper.vm as unknown as { edit(account: typeof ACCOUNT): void }).edit(ACCOUNT)
    await flushPromises()

    expectGroups(wrapper.element, 10)
    expectLabels(wrapper.element, 8, 2, '0px')
    // the checkbox sits inside the password group and must not become a field label
    expect(styles(wrapper.get('.form-group .inline-check').element, 'display', 'flexDirection', 'rowGap', 'fontWeight'))
      .toEqual({ display: 'flex', flexDirection: 'row', rowGap: '4px', fontWeight: '400' })
  })

  it('DunningSettings: every stage', async () => {
    const api = { settings: vi.fn().mockResolvedValue(STAGES) }
    const wrapper = await show(DunningSettings, 'components/settings/DunningSettings.vue', { api })

    expectGroups(wrapper.element, 9)
    expectLabels(wrapper.element, 6, 3, '0px')
  })

  it('SendMailModal: wins over the shared modal styles, which keep the label margin', async () => {
    const wrapper = await show(SendMailModal, 'components/documents/SendMailModal.vue', { visible: true, documentId: 7 })
    const panel = wrapper.get('.modal-panel').element

    expectGroups(panel, 5)
    expectLabels(panel, 3, 2, '4px')
    const checks = wrapper.findAll('.inline-check')
    expect(checks).toHaveLength(2)
    for (const check of checks) {
      expect(styles(check.element, 'display', 'rowGap', 'marginBottom')).toEqual({ display: 'flex', rowGap: '8px', marginBottom: '0px' })
      expect(getComputedStyle(check.element).fontWeight).not.toBe('500')
    }
  })

  it('CreateDunningModal: wins over the shared modal styles, which keep the label margin', async () => {
    const api = { settings: vi.fn().mockResolvedValue(STAGES) }
    const wrapper = await show(CreateDunningModal, 'components/documents/CreateDunningModal.vue', { visible: true, invoiceId: 7, api })
    const panel = wrapper.get('.modal-panel').element

    expectGroups(panel, 4)
    expectLabels(panel, 3, 1, '4px')
  })
})

describe('field groups everywhere else', () => {
  const FIELD = '<div class="form-group"><label>Name</label><span class="field-label">Text</span></div>'

  it('a dialog of its own keeps the shared modal styles', () => {
    document.body.innerHTML = `<div class="modal-panel modal-panel-lg"><form>${FIELD}</form></div>`

    expect(styles(document.querySelector('.form-group')!, 'display', 'marginBottom')).toEqual({ display: 'block', marginBottom: '16px' })
    expect(styles(document.querySelector('label')!, 'display', 'marginBottom', 'fontWeight', 'color'))
      .toEqual({ display: 'block', marginBottom: '4px', fontWeight: '600', color: 'rgb(55, 65, 81)' })
    expect(getComputedStyle(document.querySelector('.field-label')!).fontWeight).not.toBe('500')
  })

  it('a form outside a dialog gets no shared field styles', () => {
    document.body.innerHTML = `<form>${FIELD}</form>`

    expect(getComputedStyle(document.querySelector('.form-group')!).display).toBe('block')
    for (const element of document.querySelectorAll('label, .field-label')) {
      expect(['500', '600']).not.toContain(getComputedStyle(element).fontWeight)
    }
  })
})
