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
const adapter = { sign: vi.fn() }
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

    expect(prepareRefund).toHaveBeenCalledWith({ network: 'preprod', funderAddress: PAYEE, bountyUtxo: EXPIRED.utxo })
    expect(signAndSubmit).toHaveBeenCalledWith(adapter, 'preprod', '84a4')
    expect(wrapper.find('.done').text()).toContain('refund-tx')
    expect(market.spendingOn(EXPIRED)).toMatchObject({ kind: 'refund', transactionId: 'refund-tx' })
    market.stop()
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
