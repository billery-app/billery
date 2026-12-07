import { describe, expect, it } from 'vitest'
import { isEncryptedExport } from './companyExportService.ts'

describe('isEncryptedExport', () => {
  it('recognises the encrypted export by its first bytes', async () => {
    expect(await isEncryptedExport(new Blob(['BLRYENC1rest']))).toBe(true)
    expect(await isEncryptedExport(new Blob(['PK\u0003\u0004zip']))).toBe(false)
    expect(await isEncryptedExport(new Blob(['BLRY']))).toBe(false)
  })
})
