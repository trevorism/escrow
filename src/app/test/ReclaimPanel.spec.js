import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import ReclaimPanel from '../src/components/ReclaimPanel.vue'
import { MARKET, createMarket } from '../src/market'
import { fetchOpenBounties, prepareRefund, signAndSubmit } from '../src/bounties'
import { __auth } from '@trevorism/ui-auth'
import { PAYEE, bounty, stubs } from './support'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, prepareRefund: vi.fn(), signAndSubmit: vi.fn(), fetchOpenBounties: vi.fn() }
})

vi.mock('@trevorism/ui-auth', async () => {
  const { ref } = await import('vue')
  const isAuthenticated = ref(false)
  const login = vi.fn()
  return { useAuth: () => ({ isAuthenticated, login }), __auth: { isAuthenticated, login } }
})

const EXPIRED = bounty({ expired: true, deadline: Date.now() - 1000, lovelace: 25_000_000 })
const FUNDING = [{ txHash: 'dd'.repeat(32), outputIndex: 1 }]
const COLLATERAL = [{ txHash: 'ee'.repeat(32), outputIndex: 0 }]
const CHANGE = 'addr_test1wq3y6ezg0gw5pfwpklx259xrgh35cjfy8r3lutuftyavurs2a0ygf'
const adapter = { sign: vi.fn(), coins: vi.fn(), collateral: vi.fn() }
let market

function mountPanel() {
  return mount(ReclaimPanel, {
    props: { bounty: EXPIRED, network: 'preprod' },
    global: { stubs: { ...stubs, WalletConnect: { template: '<div class="picker"><slot /></div>' } }, provide: { [MARKET]: market } }
  })
}

beforeEach(() => {
  market = createMarket()
  __auth.isAuthenticated.value = false
  __auth.login.mockReset()
  prepareRefund.mockReset()
  signAndSubmit.mockReset()
  adapter.coins.mockReset()
  adapter.coins.mockResolvedValue(FUNDING)
  adapter.collateral.mockReset()
  adapter.collateral.mockResolvedValue(COLLATERAL)
  fetchOpenBounties.mockReset()
  fetchOpenBounties.mockResolvedValue([EXPIRED])
})

describe('ReclaimPanel', () => {
  it('explains that only the funder can take an expired bounty back', () => {
    const wrapper = mountPanel()

    expect(wrapper.text()).toContain('The wallet that funded it can take the 25 ADA back')
    expect(wrapper.find('.picker').text()).toBe('Connect the wallet that funded it.')
  })

  it('will not offer a refund to a wallet that did not fund it', () => {
    market.connected({ label: 'Lace', address: 'addr_test1wq3y6ezg0gw5pfwpklx259xrgh35cjfy8r3lutuftyavurs2a0ygf', adapter })

    const wrapper = mountPanel()

    expect(wrapper.find('.not-funder').exists()).toBe(true)
    expect(wrapper.find('.go').exists()).toBe(false)
  })

  it('keeps the wallet picker in view, so the funder can switch to the wallet that locked it', () => {
    market.connected({ label: 'Lace', address: 'addr_test1wq3y6ezg0gw5pfwpklx259xrgh35cjfy8r3lutuftyavurs2a0ygf', adapter })

    const wrapper = mountPanel()

    expect(wrapper.find('.not-funder').text()).toContain('Use the wallet, or the account, that locked it.')
    expect(wrapper.find('.picker').exists()).toBe(true)
  })

  it('asks the funder to log in, because the service relays transactions only for signed-in users', async () => {
    market.connected({ label: 'Lace', address: PAYEE, adapter })
    const wrapper = mountPanel()

    await wrapper.find('.log-in').trigger('click')

    expect(__auth.login).toHaveBeenCalled()
  })

  it('reclaims with the funder wallet and follows the refund until it lands', async () => {
    __auth.isAuthenticated.value = true
    market.connected({ label: 'Lace', address: PAYEE, adapter })
    prepareRefund.mockResolvedValue({ cborHex: '84a4' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'refund-tx' })
    const wrapper = mountPanel()

    await wrapper.find('.go').trigger('click')
    await flushPromises()

    expect(prepareRefund).toHaveBeenCalledWith({
      network: 'preprod',
      refundAddress: PAYEE,
      bountyUtxo: EXPIRED.utxo,
      fundingUtxos: FUNDING,
      collateralUtxos: COLLATERAL
    })
    expect(signAndSubmit).toHaveBeenCalledWith(adapter, 'preprod', '84a4')
    expect(wrapper.find('.done').text()).toContain('refund-tx')
    expect(market.spendingOn(EXPIRED)).toMatchObject({ kind: 'refund', transactionId: 'refund-tx' })
    market.stop()
  })

  it('recognizes the funder among all of a wallet\'s addresses, not just the one it hands out for change', async () => {
    __auth.isAuthenticated.value = true
    market.connected({ label: 'Eternl', address: CHANGE, addresses: [CHANGE, PAYEE], adapter })
    prepareRefund.mockResolvedValue({ cborHex: '84a4' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'refund-tx' })
    const wrapper = mountPanel()

    expect(wrapper.find('.not-funder').exists()).toBe(false)
    await wrapper.find('.go').trigger('click')
    await flushPromises()

    expect(prepareRefund).toHaveBeenCalledWith(expect.objectContaining({ refundAddress: CHANGE, fundingUtxos: FUNDING }))
    expect(wrapper.find('.done').text()).toContain('refund-tx')
    market.stop()
  })

  it('says so when the wallet has nothing left to pay the fee with', async () => {
    __auth.isAuthenticated.value = true
    market.connected({ label: 'Lace', address: PAYEE, adapter })
    adapter.coins.mockResolvedValue([])
    const wrapper = mountPanel()

    await wrapper.find('.go').trigger('click')
    await flushPromises()

    expect(prepareRefund).not.toHaveBeenCalled()
    expect(wrapper.find('.problem').text()).toContain('no free coins to pay it')
  })

  it('shows why the network refused the refund', async () => {
    __auth.isAuthenticated.value = true
    market.connected({ label: 'Lace', address: PAYEE, adapter })
    prepareRefund.mockResolvedValue({ cborHex: '84a4' })
    signAndSubmit.mockResolvedValue({ accepted: false, message: 'OutsideValidityIntervalUTxO' })
    const wrapper = mountPanel()

    await wrapper.find('.go').trigger('click')
    await flushPromises()

    expect(wrapper.find('.problem').text()).toBe('OutsideValidityIntervalUTxO')
  })
})
