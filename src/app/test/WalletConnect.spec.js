import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import WalletConnect from '../src/components/WalletConnect.vue'

const ENTERPRISE_TESTNET_HEX = '609493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e'

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-select': { template: '<select />', props: ['modelValue', 'options'] },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
}

function fakeWallet(overrides = {}) {
  return {
    name: 'Lace',
    apiVersion: '0.1.0',
    enable: () => Promise.resolve({
      getNetworkId: () => Promise.resolve(0),
      getChangeAddress: () => Promise.resolve(ENTERPRISE_TESTNET_HEX),
      ...overrides
    })
  }
}

beforeEach(() => {
  window.cardano = {}
})

afterEach(() => {
  vi.useRealTimers()
  delete window.cardano
})

describe('WalletConnect', () => {
  it('tells the user to install a wallet when none is injected', () => {
    const wrapper = mount(WalletConnect, { global: { stubs } })

    expect(wrapper.text()).toContain('No Cardano wallet found')
  })

  // @vue/test-utils flushes with a real setTimeout, so fake timers only go on for the one
  // test that needs to fast forward the rescan, and come back off before anything is awaited.
  it('picks up a wallet that injects itself after the first paint', async () => {
    vi.useFakeTimers()
    const wrapper = mount(WalletConnect, { global: { stubs } })
    window.cardano = { lace: fakeWallet() }

    vi.advanceTimersByTime(1500)
    vi.useRealTimers()
    await flushPromises()

    expect(wrapper.text()).not.toContain('No Cardano wallet found')
  })

  it('announces the address and network once connected', async () => {
    window.cardano = { lace: fakeWallet() }
    const wrapper = mount(WalletConnect, { global: { stubs } })
    await flushPromises()

    await wrapper.find('.connect').trigger('click')
    await flushPromises()

    const emitted = wrapper.emitted('connected')
    expect(emitted).toHaveLength(1)
    expect(emitted[0][0].network).toBe('preprod')
    expect(emitted[0][0].address.startsWith('addr_test1')).toBe(true)
    expect(wrapper.text()).toContain('preprod')
  })

  it('does not report a connection when the wallet shares no address', async () => {
    window.cardano = { lace: fakeWallet({ getChangeAddress: () => Promise.reject(new Error('refused')) }) }
    const wrapper = mount(WalletConnect, { global: { stubs } })
    await flushPromises()

    await wrapper.find('.connect').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('connected')).toBeUndefined()
    expect(wrapper.text()).toContain('did not share an address')
  })
})
