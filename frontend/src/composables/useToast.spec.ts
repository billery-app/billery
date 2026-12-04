// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { dismissToast, holdToast, releaseToast, runToastAction, showToast, toasts } from './useToast.ts'

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  toasts.splice(0).forEach(toast => dismissToast(toast.id))
  vi.useRealTimers()
})

describe('useToast', () => {
  it('shows a toast and closes it after its time', () => {
    showToast('Gespeichert', { timeout: 1000 })
    expect(toasts.map(t => t.message)).toEqual(['Gespeichert'])
    vi.advanceTimersByTime(999)
    expect(toasts).toHaveLength(1)
    vi.advanceTimersByTime(1)
    expect(toasts).toHaveLength(0)
  })

  it('keeps a toast while the user rests on it', () => {
    const id = showToast('Bezahlt', { timeout: 1000 })
    holdToast(id)
    vi.advanceTimersByTime(5000)
    expect(toasts).toHaveLength(1)
    releaseToast(id)
    vi.advanceTimersByTime(1000)
    expect(toasts).toHaveLength(0)
  })

  it('runs its action once and closes it', async () => {
    const run = vi.fn()
    const id = showToast('Bezahlt', { action: { label: 'Rückgängig', run } })
    await runToastAction(id)
    await runToastAction(id)
    expect(run).toHaveBeenCalledTimes(1)
    expect(toasts).toHaveLength(0)
  })
})
