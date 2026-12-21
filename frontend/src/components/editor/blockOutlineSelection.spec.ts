/**
 * The selection of `BlockOutline` when no block is selected (#39): the sidebar passes `null`, and
 * the prop's default is `null` as well. Correcting the prop's type must keep both.
 */
import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import BlockOutline from './BlockOutline.vue'
import { createDefaultBlocks } from '../../utils/template/blockModel.ts'

const blocks = createDefaultBlocks()

function selectedStates(props: { selectedId?: string | null }) {
  const wrapper = mount(BlockOutline, { props: { blocks, ...props } })
  const items = wrapper.findAll('.outline-item')
  const result = {
    prop: wrapper.props('selectedId'),
    marked: items.filter(item => item.classes('selected')).length,
    aria: items.map(item => item.attributes('aria-selected'))
  }
  wrapper.unmount()
  return result
}

describe('BlockOutline selection', () => {
  const warn = vi.spyOn(console, 'warn')
  beforeEach(() => {
    warn.mockClear()
  })
  afterEach(() => {
    expect(warn, 'Vue must not warn about the selectedId prop').not.toHaveBeenCalled()
  })

  it.each([
    ['is left out', {}],
    ['is null', { selectedId: null }]
  ])('marks no block when the selection %s', (_case, props) => {
    expect(selectedStates(props)).toEqual({ prop: null, marked: 0, aria: blocks.map(() => 'false') })
  })

  it('marks exactly the selected block', () => {
    const selectedId = blocks[1].id
    expect(selectedStates({ selectedId })).toEqual({
      prop: selectedId,
      marked: 1,
      aria: blocks.map(block => String(block.id === selectedId))
    })
  })
})
