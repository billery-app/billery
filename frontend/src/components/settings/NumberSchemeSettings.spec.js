import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import NumberSchemeSettings from './NumberSchemeSettings.vue'
import { dismissToast, toasts } from '../../composables/useToast.ts'

const YEAR = new Date().getFullYear()
const scheme = (documentTypeId, prefix, nextSequence, extra = {}) => ({
  documentTypeId,
  prefix,
  pattern: '{präfix}-{jahr}-{nr:3}',
  yearly: true,
  year: YEAR,
  nextSequence,
  nextNumber: `${prefix}-${YEAR}-${String(nextSequence).padStart(3, '0')}`,
  ...extra
})
const ROWS = [scheme(1, 'RE', 8), scheme(2, 'AN', 1)]

async function mountSettings(api) {
  const wrapper = mount(NumberSchemeSettings, { props: { api } })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  toasts.splice(0).forEach(toast => dismissToast(toast.id))
})

describe('NumberSchemeSettings (#82)', () => {
  it('previews the next number as typed: prefix, structure and next counter', async () => {
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change: vi.fn() })
    expect(wrapper.find('[data-testid="next-1"]').text()).toBe(`RE-${YEAR}-008`)

    await wrapper.find('[data-testid="prefix-1"]').setValue('R')
    expect(wrapper.find('[data-testid="next-1"]').text()).toBe(`R-${YEAR}-008`)
    await wrapper.find('[data-testid="pattern-1"]').setValue('{jahr}-{nr:4}')
    await wrapper.find('[data-testid="sequence-1"]').setValue(816)
    expect(wrapper.find('[data-testid="next-1"]').text()).toBe(`${YEAR}-0816`)
    expect(wrapper.text()).toContain('Rechnung')
  })

  it('sends only the changed types, trimmed, and shows what the server stored', async () => {
    const stored = [scheme(1, 'R', 816, { pattern: 'R{nr}', yearly: false }), ROWS[1]]
    const change = vi.fn().mockResolvedValue(stored)
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change })
    expect(wrapper.find('[data-testid="prefix-save"]').attributes('disabled')).toBeDefined()

    await wrapper.find('[data-testid="prefix-1"]').setValue(' R ')
    await wrapper.find('[data-testid="pattern-1"]').setValue(' R{nr} ')
    await wrapper.find('[data-testid="yearly-1"]').setValue(false)
    await wrapper.find('[data-testid="sequence-1"]').setValue(816)
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(change).toHaveBeenCalledWith([{ documentTypeId: 1, prefix: 'R', pattern: 'R{nr}', yearly: false, nextSequence: 816 }])
    expect(wrapper.find('[data-testid="pattern-1"]').element.value).toBe('R{nr}')
    expect(toasts[0].message).toBe('Nummernkreise gespeichert.')
  })

  it.each([
    ['an invalid prefix', 'prefix-1', 'R/E', 'geht nicht'],
    ['the same prefix as another type, in other case', 'prefix-1', 'an', 'mehrfach vergeben'],
    ['a structure without counter', 'pattern-1', '{präfix}-{jahr}', 'genau ein Zähler'],
    ['a yearly counter without the year', 'pattern-1', 'R{nr}', 'braucht das Jahr'],
    ['a lower next counter', 'sequence-1', 7, 'nur erhöht werden (mindestens 8)']
  ])('does not send %s', async (_, field, value, message) => {
    const change = vi.fn()
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change })
    await wrapper.find(`[data-testid="${field}"]`).setValue(value)
    expect(wrapper.text()).toContain(message)
    expect(wrapper.find('[data-testid="prefix-save"]').attributes('disabled')).toBeDefined()
    await wrapper.find('form').trigger('submit')
    expect(change).not.toHaveBeenCalled()
  })

  it('shows the refusal of the server (a number a document carries would come again)', async () => {
    const change = vi.fn().mockRejectedValue(new Error('Mit diesem Schema käme die Nummer AN-2026-001 noch einmal'))
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change })
    await wrapper.find('[data-testid="pattern-1"]').setValue('AN-{jahr}-{nr}')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-testid="prefix-error"]').text()).toContain('AN-2026-001')
    expect(wrapper.find('[data-testid="pattern-1"]').element.value).toBe('AN-{jahr}-{nr}')
  })
})
