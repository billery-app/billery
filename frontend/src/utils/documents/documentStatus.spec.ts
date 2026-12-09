// @vitest-environment node -- pure logic, no DOM
import { describe, expect, it } from 'vitest'
import { CANCELLED, PAID, SENT, isDunningDue } from './documentStatus.ts'

const PAST = '2020-01-01'
const FUTURE = '2999-01-01'
const overdue = { documentTypeId: 1, documentStatusId: SENT, dueDate: PAST }

/** Mirrors the backend filter `dunningDue` (`InvoiceListQuery`, #70). */
describe('isDunningDue', () => {
  it.each([
    ['an overdue invoice never dunned', overdue, true],
    ['an overdue invoice whose last deadline passed', { ...overdue, dunning: { stage: 0, dueDate: PAST } }, true],
    ['a deadline still running', { ...overdue, dunning: { stage: 0, dueDate: FUTURE } }, false],
    ['the last stage reached', { ...overdue, dunning: { stage: 2, dueDate: PAST } }, false],
    ['an invoice not yet due', { ...overdue, dueDate: FUTURE }, false],
    ['a paid invoice', { ...overdue, documentStatusId: PAID }, false],
    ['a cancelled invoice', { ...overdue, documentStatusId: CANCELLED }, false],
    ['an offer', { ...overdue, documentTypeId: 2 }, false],
    ['nothing', null, false]
  ])('%s → %s', (_name, doc, expected) => {
    expect(isDunningDue(doc)).toBe(expected)
  })
})
