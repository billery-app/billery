import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import NumberPrefixSettings from './NumberPrefixSettings.vue'
import { dismissToast, toasts } from '../composables/useToast.ts'

const ROWS = [
  { documentTypeId: 1, prefix: 'RE', year: 2026, nextSequence: 8, nextNumber: 'RE-2026-008' },
  { documentTypeId: 2, prefix: 'AN', year: 2026, nextSequence: 1, nextNumber: 'AN-2026-001' }
]

async function mountSettings(api) {
  const wrapper = mount(NumberPrefixSettings, { props: { api } })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  toasts.splice(0).forEach(toast => dismissToast(toast.id))
})

describe('NumberPrefixSettings', () => {
  it('shows every type with its prefix and previews the next number as typed', async () => {
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change: vi.fn() })
    expect(wrapper.find('[data-testid="next-1"]').text()).toBe('RE-2026-008')
    await wrapper.find('[data-testid="prefix-1"]').setValue('R')
    expect(wrapper.find('[data-testid="next-1"]').text()).toBe('R-2026-008')
    expect(wrapper.text()).toContain('Rechnung')
  })

  it('sends only the changed prefixes, trimmed, and shows what the server stored', async () => {
    const change = vi.fn().mockResolvedValue([{ ...ROWS[0], prefix: 'R', nextNumber: 'R-2026-008' }, ROWS[1]])
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change })
    expect(wrapper.find('[data-testid="prefix-save"]').attributes('disabled')).toBeDefined()
    await wrapper.find('[data-testid="prefix-1"]').setValue(' R ')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(change).toHaveBeenCalledWith({ 1: 'R' })
    expect(wrapper.find('[data-testid="prefix-1"]').element.value).toBe('R')
    expect(toasts[0].message).toBe('Nummernkreise gespeichert.')
  })

  it.each([
    ['an invalid prefix', 'R/E', 'geht nicht'],
    ['the same prefix as another type, in other case', 'an', 'mehrfach vergeben']
  ])('does not send %s', async (_, value, message) => {
    const change = vi.fn()
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change })
    await wrapper.find('[data-testid="prefix-1"]').setValue(value)
    expect(wrapper.text()).toContain(message)
    expect(wrapper.find('[data-testid="prefix-save"]').attributes('disabled')).toBeDefined()
    await wrapper.find('form').trigger('submit')
    expect(change).not.toHaveBeenCalled()
  })

  it('shows the refusal of the server (a prefix another type already carries)', async () => {
    const change = vi.fn().mockRejectedValue(new Error('Das Präfix „SR“ tragen schon Dokumente eines anderen Typs'))
    const wrapper = await mountSettings({ list: vi.fn().mockResolvedValue(ROWS), change })
    await wrapper.find('[data-testid="prefix-1"]').setValue('SR')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-testid="prefix-error"]').text()).toContain('„SR“')
    expect(wrapper.find('[data-testid="prefix-1"]').element.value).toBe('SR')
  })
})
