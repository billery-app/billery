import { describe, expect, it, vi } from 'vitest'
import { hasChosenLanguage, loadLanguage } from './preferencesService.js'
import { currentLanguage } from '../../i18n/index.js'

describe('loadLanguage (#15)', () => {
  it('applies the stored language and sets the page language', async () => {
    expect(await loadLanguage({ get: vi.fn().mockResolvedValue({ language: 'en' }) })).toBe('en')
    expect(currentLanguage()).toBe('en')
    expect(document.documentElement.lang).toBe('en')
  })

  it('stays German without a choice, with an unknown one, or when the server does not answer', async () => {
    expect(await loadLanguage({ get: vi.fn().mockResolvedValue({ language: null }) })).toBe('de')
    expect(await loadLanguage({ get: vi.fn().mockResolvedValue({ language: 'xx' }) })).toBe('de')
    expect(await loadLanguage({ get: vi.fn().mockRejectedValue(new Error('500')) })).toBe('de')
    expect(currentLanguage()).toBe('de')
  })

  it('knows whether a language was chosen, so the first start can ask for one', async () => {
    await loadLanguage({ get: vi.fn().mockResolvedValue({ language: 'en' }) })
    expect(hasChosenLanguage()).toBe(true)
    await loadLanguage({ get: vi.fn().mockResolvedValue({ language: null }) })
    expect(hasChosenLanguage()).toBe(false)
    await loadLanguage({ get: vi.fn().mockResolvedValue({ language: 'xx' }) })
    expect(hasChosenLanguage()).toBe(false)
    // an unreadable answer never asks: the app must not stand in the way when the server is ill
    await loadLanguage({ get: vi.fn().mockRejectedValue(new Error('500')) })
    expect(hasChosenLanguage()).toBe(true)
  })
})
