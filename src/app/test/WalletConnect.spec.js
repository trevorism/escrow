import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import WalletConnect from '../src/components/WalletConnect.vue'
import { MARKET, createMarket } from '../src/market'
import { stubs } from './support'

const ENTERPRISE_TESTNET_HEX = '609493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e'

function fakeApi(overrides = {}) {
  return {
    getNetworkId: () => Promise.resolve(0),
    getChangeAddress: () => Promise.resolve(ENTERPRISE_TESTNET_HEX),
    signTx: () => Promise.resolve('a10081825820witness'),
    ...overrides
  }
}

function fakeWallet(overrides = {}, name = 'Lace') {
  return { name, apiVersion: '0.1.0', enable: () => Promise.resolve(fakeApi(overrides)) }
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

let market

function mountConnect(slots = {}) {
  return mount(WalletConnect, { slots, global: { stubs, provide: { [MARKET]: market } } })
}

beforeEach(() => {
  window.cardano = {}
  market = createMarket()
})

afterEach(() => {
  vi.useRealTimers()
  delete window.cardano
})

describe('WalletConnect', () => {
  it('tells the user how to get a wallet when none is injected', () => {
    const wrapper = mountConnect()

    expect(wrapper.find('.missing').text()).toContain('No Cardano wallet found')
    expect(wrapper.find('.missing').text()).toContain('preprod')
  })

  it('picks up a wallet that injects itself after the first paint', async () => {
    vi.useFakeTimers()
    const wrapper = mountConnect()
    expect(wrapper.find('.choice').exists()).toBe(false)

    window.cardano = { lace: fakeWallet() }
    await vi.advanceTimersByTimeAsync(400)

    expect(wrapper.find('.choice').text()).toContain('Lace')
  })

  it('offers every wallet it finds, under the prompt it was given', async () => {
    window.cardano = { lace: fakeWallet(), eternl: fakeWallet({}, 'Eternl') }
    const wrapper = mountConnect({ default: 'Connect the wallet that funded it.' })
    await flushPromises()

    expect(wrapper.findAll('.choice').map((choice) => choice.text())).toEqual(['Lace', 'Eternl'])
    expect(wrapper.find('.prompt').text()).toBe('Connect the wallet that funded it.')
  })

  it('shares the connection with the whole board, so one connection serves every page', async () => {
    window.cardano = { lace: fakeWallet() }
    const wrapper = mountConnect()
    await flushPromises()

    await wrapper.find('.choice').trigger('click')
    await flushPromises()

    expect(market.state.wallet.label).toBe('Lace')
    expect(market.state.wallet.address).toMatch(/^addr_test1/)
    expect(market.state.wallet.addresses).toEqual([market.state.wallet.address])
    expect(wrapper.emitted('connected')[0][0].address).toBe(market.state.wallet.address)
    expect(wrapper.find('.connected').text()).toContain('Lace connected')
  })

  it('lets the user switch to another wallet', async () => {
    window.cardano = { lace: fakeWallet(), eternl: fakeWallet({}, 'Eternl') }
    market.connected({ label: 'Lace', address: 'addr_test1me' })
    const wrapper = mountConnect()
    await flushPromises()

    await wrapper.find('.switch').trigger('click')

    expect(market.state.wallet).toBe(null)
    expect(wrapper.findAll('.choice').map((choice) => choice.text())).toEqual(['Lace', 'Eternl'])
  })

  it('hands back an adapter that can sign, not one that only looks connected', async () => {
    window.cardano = { lace: fakeWallet() }
    const wrapper = mountConnect()
    await flushPromises()

    await wrapper.find('.choice').trigger('click')
    await flushPromises()

    await expect(market.state.wallet.adapter.sign('84a3')).resolves.toBe('a10081825820witness')
  })

  it('signs with the wallet it actually connected when a rescan lands while the popup is open', async () => {
    const { wallet, approve } = slowWallet()
    window.cardano = { lace: wallet }
    const wrapper = mountConnect()
    await flushPromises()

    wrapper.find('.choice').trigger('click')
    await flushPromises()
    wrapper.vm.rescan()
    approve()
    await flushPromises()

    await expect(market.state.wallet.adapter.sign('84a3')).resolves.toBe('a10081825820witness')
  })

  it('keeps the same adapter instance across a rescan, so a reference held elsewhere cannot go dead', async () => {
    window.cardano = { lace: fakeWallet() }
    const wrapper = mountConnect()
    await flushPromises()
    const found = wrapper.vm.wallets[0]

    wrapper.vm.rescan()
    await flushPromises()

    expect(wrapper.vm.wallets[0]).toBe(found)
  })

  it('refuses a wallet on another network rather than building transactions it cannot sign', async () => {
    window.cardano = { lace: fakeWallet({ getNetworkId: () => Promise.resolve(1) }) }
    const wrapper = mountConnect()
    await flushPromises()

    await wrapper.find('.choice').trigger('click')
    await flushPromises()

    expect(market.state.wallet).toBe(null)
    expect(wrapper.find('.problem').text()).toBe('Lace is on mainnet. Switch it to preprod, then connect again.')
  })

  it('does not report a connection when the wallet shares no address', async () => {
    window.cardano = { lace: fakeWallet({ getChangeAddress: () => Promise.reject(new Error('refused')) }) }
    const wrapper = mountConnect()
    await flushPromises()

    await wrapper.find('.choice').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('connected')).toBeUndefined()
    expect(wrapper.text()).toContain('did not share an address')
  })
})
