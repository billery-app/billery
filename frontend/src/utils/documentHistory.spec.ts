// @vitest-environment node -- pure logic, no DOM
import { describe, expect, it } from 'vitest'
import { historyDetails, historyLabel } from './documentHistory.ts'

describe('documentHistory', () => {
  it('names the dunning actions and never shows an unknown key', () => {
    expect(historyLabel('DUNNING_CREATED')).toBe('Mahnung erstellt')
    expect(historyLabel('DUNNING_SENT')).toBe('Mahnung versendet')
    expect(historyLabel('SOMETHING_NEW')).not.toContain('SOMETHING_NEW')
  })

  it('shows old status entries with the status name and other notes as they are', () => {
    expect(historyDetails('Status 6', id => `#${id}`)).toBe('#6')
    expect(historyDetails('An: a@b.de', () => 'x')).toBe('An: a@b.de')
    expect(historyDetails(null, () => 'x')).toBe('')
  })
})
