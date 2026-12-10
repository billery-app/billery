// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { generateId, debounce } from './helpers.ts'

describe('generateId', () => {
  it('gives distinct ids with the id_ prefix', () => {
    const ids = new Set(Array.from({ length: 100 }, () => generateId()))
    expect(ids.size).toBe(100)
    for (const id of ids) expect(id).toMatch(/^id_/)
  })
})

describe('debounce', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  it('calls once, after the delay, counted from the last call', () => {
    const fn = vi.fn()
    const debounced = debounce(fn, 300)

    debounced()
    vi.advanceTimersByTime(200)
    debounced()
    vi.advanceTimersByTime(299)
    expect(fn).not.toHaveBeenCalled()

    vi.advanceTimersByTime(1)
    expect(fn).toHaveBeenCalledTimes(1)
  })

  it('calls with the this and the arguments of the last call', () => {
    const seen = []
    const owner = { name: 'owner', run: debounce(function (value) { seen.push([this && this.name, value]) }, 300) }
    owner.run(1)
    owner.run(2)
    vi.advanceTimersByTime(300)
    expect(seen).toEqual([['owner', 2]])
  })
})
