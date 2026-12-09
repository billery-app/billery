import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import OwnerLogoField from './OwnerLogoField.vue'

/** Chooses a file in the hidden file input. */
async function choose(wrapper, file = new File(['x'], 'logo.png', { type: 'image/png' })) {
  const input = wrapper.get('[data-testid="owner-logo-file"]')
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
  await flushPromises()
}

describe('OwnerLogoField (#94)', () => {
  it('uploads a chosen image and reports its address', async () => {
    const uploader = vi.fn().mockResolvedValue('/uploads/logo.png')
    const wrapper = mount(OwnerLogoField, { props: { modelValue: '', uploader } })
    expect(wrapper.text()).toContain('Kein Logo')
    await choose(wrapper)
    expect(uploader).toHaveBeenCalledOnce()
    expect(wrapper.emitted('update:modelValue')).toEqual([['/uploads/logo.png']])
  })

  it('shows the current logo and removes it', async () => {
    const wrapper = mount(OwnerLogoField, { props: { modelValue: '/uploads/logo.png' } })
    expect(wrapper.get('img').attributes('src')).toBe('/uploads/logo.png')
    await wrapper.get('[data-testid="owner-logo-remove"]').trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([['']])
  })

  it('keeps the logo when the upload fails', async () => {
    const uploader = vi.fn().mockRejectedValue(new Error('Die Datei ist zu groß.'))
    const wrapper = mount(OwnerLogoField, { props: { modelValue: '/uploads/old.png', uploader } })
    await choose(wrapper)
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.get('[data-testid="owner-logo-file"]').element.disabled).toBe(false)
  })
})
