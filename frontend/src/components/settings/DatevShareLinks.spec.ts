import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DatevShareLinks from './DatevShareLinks.vue'
import { dismissToast, toasts } from '../../composables/useToast.ts'
import type { DatevShareLinkDto } from '../../api/types.js'

vi.mock('../../composables/useConfirm.ts', () => ({ askConfirm: vi.fn().mockResolvedValue(true) }))

const LINK: DatevShareLinkDto = {
  id: 7,
  createdAt: '2026-03-01T10:00:00',
  expiresAt: '2026-03-15T10:00:00',
  pinRequired: true,
  locked: false,
  useCount: 2,
  lastUsedAt: '2026-03-05T09:30:00'
}

function service(overrides: Record<string, unknown> = {}) {
  return {
    links: vi.fn().mockResolvedValue([LINK]),
    createLink: vi.fn().mockResolvedValue({ id: 8, token: 'tok_en-123', pin: '042317', expiresAt: '2026-03-15T10:00:00' }),
    revokeLink: vi.fn().mockResolvedValue(undefined),
    ...overrides
  }
}

async function mountLinks(api = service()) {
  const wrapper = mount(DatevShareLinks, { props: { api: api as never } })
  await flushPromises()
  return { wrapper, api }
}

afterEach(() => {
  toasts.splice(0).forEach(toast => dismissToast(toast.id))
})

describe('DatevShareLinks', () => {
  it('creates a link and shows it once, with the token only in the fragment, and its PIN', async () => {
    const { wrapper, api } = await mountLinks()

    await wrapper.find('[data-testid="datev-link-pin"]').setValue(true)
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(api.createLink).toHaveBeenCalledWith({ validDays: 14, periodFrom: undefined, periodTo: undefined, withPin: true })
    expect(wrapper.find('[data-testid="datev-link-url"]').text()).toBe(`${window.location.origin}/datev-link#tok_en-123`)
    expect(wrapper.find('[data-testid="datev-link-pin-value"]').text()).toBe('042317')
  })

  it('lists the links with their state and how often the adviser downloaded', async () => {
    const { wrapper } = await mountLinks(service({ links: vi.fn().mockResolvedValue([{ ...LINK, locked: true }]) }))

    const item = wrapper.find('[data-testid="datev-link-7"]').text()
    expect(item).toContain('Gesperrt')
    expect(item).toContain('mit PIN')
    expect(item).toContain('2× heruntergeladen')
    expect(item).toContain('jeder Zeitraum')
  })

  it('revokes a link after asking', async () => {
    const { wrapper, api } = await mountLinks()

    await wrapper.find('[data-testid="datev-link-7"] button').trigger('click')
    await flushPromises()

    expect(api.revokeLink).toHaveBeenCalledWith(7)
    expect(toasts[0].message).toBe('Link widerrufen')
  })

  it('shows a refused validity', async () => {
    const { wrapper } = await mountLinks(service({ createLink: vi.fn().mockRejectedValue(new Error('Ein Link gilt 1 bis 90 Tage.')) }))

    await wrapper.find('[data-testid="datev-link-days"]').setValue('120')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(wrapper.find('[role="alert"]').text()).toBe('Ein Link gilt 1 bis 90 Tage.')
  })
})
