/**
 * The request of `templateAPI.cloneForDocument` (#39). `DocumentLayoutSection` passes `undefined`
 * as source when no template was loaded; correcting the parameter's type must not turn that into
 * another payload.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { InvoiceTemplateDto } from '@/api/types.js'

const { post } = vi.hoisted(() => ({ post: vi.fn() }))
vi.mock('../platform/baseService.js', () => ({ apiClient: { post } }))

import templateAPI from './templateService.js'

const form: InvoiceTemplateDto = { name: 'Mein Layout' }

/** URL and body of the only request, the body as object and as the JSON on the wire. */
function request() {
  expect(post).toHaveBeenCalledTimes(1)
  const call = post.mock.calls.at(-1)
  if (!call) throw new Error('cloneForDocument sent no request')
  const [url, body] = call
  return { url, body, wire: JSON.stringify(body) }
}

describe('cloneForDocument request', () => {
  beforeEach(() => {
    post.mockReset()
    post.mockResolvedValue({ data: { id: 99, name: 'Kopie' } })
  })

  it.each([
    ['a source and a form', 6, form, { sourceTemplateId: 6, templateData: form }, '{"sourceTemplateId":6,"templateData":{"name":"Mein Layout"}}'],
    ['no form', 6, null, { sourceTemplateId: 6 }, '{"sourceTemplateId":6}'],
    ['the type default as source', null, form, { sourceTemplateId: null, templateData: form }, '{"sourceTemplateId":null,"templateData":{"name":"Mein Layout"}}'],
    ['an unknown source', undefined, form, { sourceTemplateId: undefined, templateData: form }, '{"templateData":{"name":"Mein Layout"}}']
  ])('keeps URL and payload with %s', async (_case, source, data, body, wire) => {
    const response = await templateAPI.cloneForDocument(9, source, data)

    const sent = request()
    expect(sent.url).toBe('/templates/from-document/9')
    expect(sent.body).toStrictEqual(body)
    expect(sent.wire).toBe(wire)
    expect(response.data).toEqual({ id: 99, name: 'Kopie' })
  })
})
