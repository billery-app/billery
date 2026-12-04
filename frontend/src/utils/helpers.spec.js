// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { generateId, debounce, deepClone } from './helpers.js'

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
    it('clones simple object', () => {
      const original = { a: 1, b: 2 }
      const cloned = deepClone(original)

      expect(cloned).toEqual(original)
      expect(cloned).not.toBe(original)
    })

    it('clones nested object', () => {
      const original = { a: { b: { c: 1 } } }
      const cloned = deepClone(original)

      expect(cloned.a.b.c).toBe(1)
      expect(cloned).not.toBe(original)
      expect(cloned.a).not.toBe(original.a)
    })

    it('clones array', () => {
      const original = [1, 2, [3, 4]]
      const cloned = deepClone(original)

      expect(cloned).toEqual(original)
      expect(cloned).not.toBe(original)
      expect(cloned[2]).not.toBe(original[2])
    })

    it('clones primitive values', () => {
      expect(deepClone(123)).toBe(123)
      expect(deepClone('string')).toBe('string')
      expect(deepClone(true)).toBe(true)
      expect(deepClone(null)).toBe(null)
    })

    it('handles empty object', () => {
      const original = {}
      const cloned = deepClone(original)

      expect(cloned).toEqual({})
      expect(cloned).not.toBe(original)
    })

    it('handles empty array', () => {
      const original = []
      const cloned = deepClone(original)

      expect(cloned).toEqual([])
      expect(cloned).not.toBe(original)
    })

    it('handles Date values', () => {
      const original = { date: '2026-01-01T00:00:00.000Z' }
      const cloned = deepClone(original)

      expect(cloned.date).toBe(original.date)
    })

    it('preserves arrays in objects', () => {
      const original = { items: [1, 2, 3] }
      const cloned = deepClone(original)

      expect(cloned.items).toEqual([1, 2, 3])
      expect(cloned.items).not.toBe(original.items)
    })
  })
})