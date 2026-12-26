import { describe, expect, it, vi } from 'vitest'

const { post } = vi.hoisted(() => ({ post: vi.fn() }))
vi.mock('../platform/baseService.js', () => ({ apiClient: { post, get: vi.fn() } }))

import companyExport, { isEncryptedExport, type ImportReport } from './companyExportService.ts'

describe('isEncryptedExport', () => {
  it('recognises the encrypted export by its first bytes', async () => {
    expect(await isEncryptedExport(new Blob(['BLRYENC1rest']))).toBe(true)
    expect(await isEncryptedExport(new Blob(['PK\u0003\u0004zip']))).toBe(false)
    expect(await isEncryptedExport(new Blob(['BLRY']))).toBe(false)
  })
})

/** The import with the accepted contract versions (#172); typed loosely until it takes them. */
type ImportWithVersions = (
  file: Blob,
  password: string,
  accepted?: { termsVersion?: string, dpaVersion?: string }
) => Promise<ImportReport & { tenantId?: number }>

describe('companyExport.importFile (#172)', () => {
  it('sends the accepted contract versions as headers and returns the company it imported into', async () => {
    post.mockResolvedValue({ data: { rows: {}, missingFiles: 0, skippedColumns: [], tenantId: 9 } })
    const importFile = companyExport.importFile as unknown as ImportWithVersions

    await importFile(new Blob(['PK']), '')
    const plain = post.mock.calls[0][2].headers
    expect(plain['X-Billery-Terms-Version']).toBeUndefined()
    expect(plain['X-Billery-Dpa-Version']).toBeUndefined()

    const report = await importFile(new Blob(['PK']), '', { termsVersion: '2027-01', dpaVersion: '1.1' })
    expect(post.mock.calls[1][0]).toBe('/company/import')
    const headers = post.mock.calls[1][2].headers
    expect(headers['X-Billery-Terms-Version']).toBe('2027-01')
    expect(headers['X-Billery-Dpa-Version']).toBe('1.1')
    expect(report.tenantId).toBe(9)
  })
})
