import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import App from '../src/App.vue'
import { createMarket } from '../src/market'
import { fetchFeeds, fetchOpenBounties, fetchScript } from '../src/bounties'
import { mountWith } from './support'

vi.mock('@trevorism/ui-header-bar', () => ({ MenuBar: { name: 'MenuBar', template: '<nav class="menu" />' } }))

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, fetchOpenBounties: vi.fn(), fetchScript: vi.fn(), fetchFeeds: vi.fn() }
})

const SCRIPT = { address: 'addr_test1wpaa3ytcvezkeedjk9ccmhtjn6rd7m4fl9c3y89h6dkdxsgqqp9qz', scriptHash: '224d6448' }

let market

async function mountApp() {
  const mounted = await mountWith(App, { market, extraStubs: { RouterView: { template: '<div class="page" />' } } })
  await flushPromises()
  return mounted
}

beforeEach(() => {
  market = createMarket()
  fetchOpenBounties.mockReset()
  fetchScript.mockReset()
  fetchFeeds.mockReset()
  fetchOpenBounties.mockResolvedValue([])
  fetchScript.mockResolvedValue(SCRIPT)
  fetchFeeds.mockResolvedValue({ feedPolicyId: '1dc1' })
})

describe('App', () => {
  it('reads the board and the oracle terms as soon as it opens', async () => {
    await mountApp()

    expect(fetchOpenBounties).toHaveBeenCalledWith('preprod')
    expect(fetchScript).toHaveBeenCalledWith('preprod')
    expect(fetchFeeds).toHaveBeenCalledWith('preprod')
    expect(market.state.loaded).toBe(true)
    expect(market.state.terms).toEqual({ feedPolicyId: '1dc1' })
  })

  it('names the contract that holds the money, so anyone can check it', async () => {
    const { wrapper } = await mountApp()

    const contract = wrapper.find('footer a')
    expect(contract.text()).toBe(SCRIPT.address)
    expect(contract.attributes('href')).toBe(`https://preprod.cardanoscan.io/address/${SCRIPT.address}`)
    expect(wrapper.find('footer').text()).toContain('validator 224d6448')
  })

  it('leaves the contract out of the footer until it is known', async () => {
    fetchScript.mockRejectedValue(new Error('down'))

    const { wrapper } = await mountApp()

    expect(wrapper.find('footer').text()).not.toContain('held by the contract')
    expect(wrapper.find('footer').text()).toContain('What you have to trust')
  })

  it('stops polling when it closes', async () => {
    const stop = vi.spyOn(market, 'stop')
    const { wrapper } = await mountApp()

    wrapper.unmount()

    expect(stop).toHaveBeenCalled()
  })
})
