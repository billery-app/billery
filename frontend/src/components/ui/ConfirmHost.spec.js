import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ConfirmHost from './ConfirmHost.vue'
import { askConfirm } from '../../composables/useConfirm.ts'

const mounted = []
function host() {
  const wrapper = mount(ConfirmHost, { attachTo: document.body })
  mounted.push(wrapper)
  return wrapper
}

afterEach(() => {
  mounted.splice(0).forEach(wrapper => wrapper.unmount())
  vi.restoreAllMocks()
})

describe('ConfirmHost', () => {
  it('answers true for the agreeing button and shows its label', async () => {
    const wrapper = host()
    const answer = askConfirm({ message: 'Wirklich löschen?', confirmLabel: 'Löschen', danger: true })
    await flushPromises()
    expect(wrapper.find('[data-testid="confirm-dialog"]').text()).toContain('Wirklich löschen?')
    const ok = wrapper.find('[data-testid="confirm-ok"]')
    expect(ok.text()).toBe('Löschen')
    expect(ok.classes()).toContain('btn-danger')
    expect(document.activeElement).toBe(ok.element)
    await ok.trigger('click')
    expect(await answer).toBe(true)
    expect(wrapper.find('[data-testid="confirm-dialog"]').exists()).toBe(false)
  })

  it('answers false for cancel and for Escape', async () => {
    const wrapper = host()
    const first = askConfirm('Archivieren?')
    await flushPromises()
    await wrapper.find('[data-testid="confirm-cancel"]').trigger('click')
    expect(await first).toBe(false)

    const second = askConfirm('Archivieren?')
    await flushPromises()
    await wrapper.find('[data-testid="confirm-dialog"]').trigger('keydown', { key: 'Escape' })
    expect(await second).toBe(false)
  })

  it('falls back to window.confirm when no host is mounted', async () => {
    const browser = vi.spyOn(window, 'confirm').mockReturnValue(true)
    expect(await askConfirm('Ohne Host?')).toBe(true)
    expect(browser).toHaveBeenCalledWith('Ohne Host?')
  })
})
