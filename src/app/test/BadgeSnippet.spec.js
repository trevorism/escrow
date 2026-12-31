import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import BadgeSnippet from '../src/components/BadgeSnippet.vue'
import { stubs } from './support'

const writeText = vi.fn()

function mountSnippet() {
  return mount(BadgeSnippet, {
    props: { itemId: '42', network: 'preprod', pageUrl: 'https://escrow.example/#/bounty/aa/0' },
    global: { stubs }
  })
}

beforeEach(() => {
  writeText.mockReset()
  Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
})

afterEach(() => {
  delete navigator.clipboard
})

describe('BadgeSnippet', () => {
  it('previews the badge as the issue will show it', () => {
    const wrapper = mountSnippet()

    expect(wrapper.find('.badge-preview').attributes('src')).toBe(
      `${window.location.origin}/api/work/item/42/badge.svg?network=preprod`
    )
  })

  it('copies the Markdown to paste into the issue', async () => {
    const wrapper = mountSnippet()

    await wrapper.find('.copy-badge').trigger('click')
    await flushPromises()

    expect(writeText).toHaveBeenCalledWith(wrapper.find('.markdown').text())
    expect(wrapper.find('.markdown').text()).toContain('](https://escrow.example/#/bounty/aa/0)')
    expect(wrapper.find('.copy-badge').text()).toBe('Copied')
  })
})
