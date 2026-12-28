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

function fakeApi(overrides = {}) {
  return {
    getNetworkId: () => Promise.resolve(0),
    getChangeAddress: () => Promise.resolve(ENTERPRISE_TESTNET_HEX),
    signTx: () => Promise.resolve('a10081825820witness'),
    ...overrides
  }
}

function fakeWallet(overrides = {}) {
  return { name: 'Lace', apiVersion: '0.1.0', enable: () => Promise.resolve(fakeApi(overrides)) }
}

function slowWallet() {
  let approve
  const wallet = {
    name: 'Lace',
    apiVersion: '0.1.0',
    enable: () => new Promise((resolve) => { approve = () => resolve(fakeApi()) })
  }
  return { wallet, approve: () => approve() }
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

  it('hands back an adapter that can sign, not one that only looks connected', async () => {
    window.cardano = { lace: fakeWallet() }
    const wrapper = mount(WalletConnect, { global: { stubs } })
    await flushPromises()

    await wrapper.find('.connect').trigger('click')
    await flushPromises()

    const { adapter } = wrapper.emitted('connected')[0][0]
    await expect(adapter.sign('84a3')).resolves.toBe('a10081825820witness')
  })

  it('signs with the wallet it actually connected when a rescan lands while the popup is open', async () => {
    const { wallet, approve } = slowWallet()
    window.cardano = { lace: wallet }
    const wrapper = mount(WalletConnect, { global: { stubs } })
    await flushPromises()

    wrapper.find('.connect').trigger('click')
    await flushPromises()
    wrapper.vm.rescan()
    approve()
    await flushPromises()

    const { adapter } = wrapper.emitted('connected')[0][0]
    await expect(adapter.sign('84a3')).resolves.toBe('a10081825820witness')
  })

  it('keeps the same adapter instance across a rescan, so a reference held elsewhere cannot go dead', async () => {
    window.cardano = { lace: fakeWallet() }
    const wrapper = mount(WalletConnect, { global: { stubs } })
    await flushPromises()
    const found = wrapper.vm.wallets[0]

    wrapper.vm.rescan()
    await flushPromises()

    expect(wrapper.vm.wallets[0]).toBe(found)
  })

  it('stops rescanning once connected, because there is nothing left to discover', async () => {
    window.cardano = { lace: fakeWallet() }
    const wrapper = mount(WalletConnect, { global: { stubs } })
    await flushPromises()
    await wrapper.find('.connect').trigger('click')
    await flushPromises()
    const live = wrapper.emitted('connected')[0][0].adapter

    window.cardano = { eternl: fakeWallet(), lace: fakeWallet() }
    wrapper.vm.rescan()
    await flushPromises()

    expect(wrapper.vm.wallets.length).toBe(1)
    expect(wrapper.vm.wallets[0]).toBe(live)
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
