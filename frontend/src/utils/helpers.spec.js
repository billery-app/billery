// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { generateId, debounce, deepClone } from './helpers.ts'

describe('helpers - Real Workflows', () => {
  describe('generateId', () => {
    it('generates unique IDs', () => {
      const id1 = generateId()
      const id2 = generateId()

      expect(id1).not.toBe(id2)
    })

    it('generates string IDs', () => {
      const id = generateId()
      expect(typeof id).toBe('string')
    })

    it('generates ID with id_ prefix', () => {
      const id = generateId()
      expect(id.startsWith('id_')).toBe(true)
    })

    it('generates different IDs on consecutive calls', () => {
      const ids = new Set()
      for (let i = 0; i < 100; i++) {
        ids.add(generateId())
      }
      expect(ids.size).toBe(100)
    })
  })

  describe('debounce', () => {
    beforeEach(() => {
      vi.useFakeTimers()
    })

    afterEach(() => {
      vi.useRealTimers()
    })

    it('delays function execution', async () => {
      const fn = vi.fn()
      const debouncedFn = debounce(fn, 300)

      debouncedFn()
      expect(fn).not.toHaveBeenCalled()

      vi.advanceTimersByTime(300)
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

    it('resets timer on subsequent calls', async () => {
      const fn = vi.fn()
      const debouncedFn = debounce(fn, 300)

      debouncedFn()
      vi.advanceTimersByTime(200)
      debouncedFn()
      vi.advanceTimersByTime(200)

      expect(fn).not.toHaveBeenCalled()

      vi.advanceTimersByTime(100)
      expect(fn).toHaveBeenCalledTimes(1)
    })

    it('passes arguments to function', async () => {
      const fn = vi.fn()
      const debouncedFn = debounce(fn, 300)

      debouncedFn('arg1', 'arg2')
      vi.advanceTimersByTime(300)

      expect(fn).toHaveBeenCalledWith('arg1', 'arg2')
    })

    it('executes only once after multiple rapid calls', async () => {
      const fn = vi.fn()
      const debouncedFn = debounce(fn, 300)

      for (let i = 0; i < 10; i++) {
        debouncedFn()
      }

      vi.advanceTimersByTime(300)
      expect(fn).toHaveBeenCalledTimes(1)
    })
  })

  describe('deepClone', () => {
    // a copy equal in value, never the same object
    it.each([
      ['a simple object', { a: 1, b: 2 }],
      ['a nested object', { a: { b: { c: 1 } } }],
      ['an array', [1, 2, [3, 4]]],
      ['an empty object', {}],
      ['an empty array', []],
      ['arrays in objects', { items: [1, 2, 3] }],
      ['date strings', { date: '2026-01-01T00:00:00.000Z' }]
    ])('clones %s', (_, original) => {
      const cloned = deepClone(original)
      expect(cloned).toEqual(original)
      expect(cloned).not.toBe(original)
    })

    it('copies nested objects and arrays too', () => {
      const original = { a: { b: { c: 1 } }, list: [1, [2]] }
      const cloned = deepClone(original)
      expect(cloned.a).not.toBe(original.a)
      expect(cloned.list[1]).not.toBe(original.list[1])
    })

    it('clones primitive values', () => {
      expect(deepClone(123)).toBe(123)
      expect(deepClone('string')).toBe('string')
      expect(deepClone(true)).toBe(true)
      expect(deepClone(null)).toBe(null)
    })
  })
})
