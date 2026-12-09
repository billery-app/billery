import { afterEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../platform/baseService.js'
import { TOUR_HEADER, tourMarker } from './tourMarker.js'
import { startGuidedTour, stopGuidedTour } from '../../utils/tour/guidedTour.ts'

function adapterRecordingHeaders() {
  const adapter = vi.fn(async config => ({ data: {}, status: 200, statusText: 'OK', headers: {}, config }))
  apiClient.defaults.adapter = adapter
  return adapter
}

afterEach(() => {
  stopGuidedTour()
  tourMarker.active = false
})

describe('tour marker (#78 cleanup only deletes what the walkthrough created)', () => {
  it('marks POST requests while the walkthrough runs, and only then', async () => {
    const adapter = adapterRecordingHeaders()
    await apiClient.post('/customers', {})
    expect(adapter.mock.calls[0][0].headers.get(TOUR_HEADER)).toBeFalsy()

    startGuidedTour(null, { ownersApi: { getOwners: async () => ({ data: [] }) } })
    await apiClient.post('/customers', {})
    await apiClient.get('/customers')
    expect(adapter.mock.calls[1][0].headers.get(TOUR_HEADER)).toBe('1')
    expect(adapter.mock.calls[2][0].headers.get(TOUR_HEADER)).toBeFalsy()

    stopGuidedTour()
    await apiClient.post('/articles', {})
    expect(adapter.mock.calls[3][0].headers.get(TOUR_HEADER)).toBeFalsy()
  })
})
