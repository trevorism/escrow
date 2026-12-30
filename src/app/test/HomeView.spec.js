import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import HomeView from '../src/views/HomeView.vue'
import { createMarket } from '../src/market'
import { fetchOpenBounties } from '../src/bounties'
import { bounty, mountWith } from './support'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, fetchOpenBounties: vi.fn() }
})

const BountyList = {
  name: 'BountyList',
  props: ['bounties', 'pending', 'closed', 'now', 'network', 'loaded', 'loading', 'error'],
  emits: ['refresh'],
  template: `<button class="board" @click="$emit('refresh')">{{ bounties.length }} on {{ network }}</button>`
}
const FEE = { costLovelace: 1_000_000, marginBasisPoints: 250, minimumLovelace: 2_000_000 }

let market

function mountHome(path = '/', options = {}) {
  return mountWith(HomeView, { market, path, extraStubs: { BountyList }, ...options })
}

beforeEach(() => {
  market = createMarket()
  fetchOpenBounties.mockReset()
  fetchOpenBounties.mockResolvedValue([])
})

afterEach(() => {
  market.stop()
})

describe('HomeView', () => {
  it('gives funders and solvers each their own way in', async () => {
    const { wrapper } = await mountHome()

    expect(wrapper.find('h1').text()).toBe('Put a bounty on any GitHub issue')
    expect(JSON.parse(wrapper.find('.fund-cta').attributes('data-to'))).toEqual({ name: 'fund' })
    expect(JSON.parse(wrapper.find('.work-cta').attributes('data-to'))).toEqual({ name: 'bounties' })
  })

  it('counts only the bounties that can still be earned', async () => {
    market.state.bounties = [
      bounty({ lovelace: 50_000_000 }),
      bounty({ utxo: { txHash: 'bb22', outputIndex: 0 }, lovelace: 25_500_000 }),
      bounty({ utxo: { txHash: 'cc33', outputIndex: 0 }, lovelace: 100_000_000, expired: true })
    ]
    market.state.loaded = true

    const { wrapper } = await mountHome()

    expect(wrapper.find('.stats').text()).toMatch(/^2 open bounties ·\s+75\.5 ADA waiting to be earned$/)
  })

  it('speaks of a single bounty in the singular', async () => {
    market.state.bounties = [bounty()]
    market.state.loaded = true

    const { wrapper } = await mountHome()

    expect(wrapper.find('.stats').text()).toMatch(/^1 open bounty ·/)
  })

  it('claims no totals before the chain has been read', async () => {
    const { wrapper } = await mountHome()

    expect(wrapper.find('.stats').exists()).toBe(false)
  })

  it('shows the board of the market it belongs to, and rereads it on request', async () => {
    market.state.bounties = [bounty()]
    const { wrapper } = await mountHome()

    expect(wrapper.find('.board').text()).toBe('1 on preprod')
    await wrapper.find('.board').trigger('click')

    expect(fetchOpenBounties).toHaveBeenCalledWith('preprod')
  })

  it('states the settlement fee from the oracle terms', async () => {
    market.state.terms = { settlementFee: FEE }

    const { wrapper } = await mountHome()

    expect(wrapper.find('.cost').text()).toContain(
      'a settlement fee of 1 ADA plus 2.5% of the reward, at least 2 ADA, and the network fee'
    )
  })

  it('still answers what it costs before the terms arrive', async () => {
    const { wrapper } = await mountHome()

    expect(wrapper.find('.cost').text()).toContain('the reward, a small settlement fee, and the network fee')
  })

  it('says plainly that testnet ADA is free', async () => {
    const { wrapper } = await mountHome()

    expect(wrapper.find('.testnet').text()).toContain("Running on Cardano's preprod testnet")
    expect(wrapper.find('.example').text()).toContain('payout: addr_test1')
    expect(wrapper.text()).toContain('Is this real money?')
  })

  it('drops the testnet caveats on mainnet', async () => {
    market = createMarket('mainnet')

    const { wrapper } = await mountHome()

    expect(wrapper.find('.testnet').exists()).toBe(false)
    expect(wrapper.find('.example').text()).toContain('payout: addr1')
    expect(wrapper.text()).not.toContain('Is this real money?')
  })

  it('tells maintainers how to refuse bounties', async () => {
    const { wrapper } = await mountHome()

    expect(wrapper.find('.maintainers').text()).toContain('.github/trevorism-bounties.yml')
    expect(wrapper.find('.maintainers').text()).toContain('no-bounty')
  })

  describe('opened at /bounties', () => {
    beforeEach(() => {
      Element.prototype.scrollIntoView = vi.fn()
    })

    afterEach(() => {
      delete Element.prototype.scrollIntoView
    })

    it('scrolls straight to the board', async () => {
      const { wrapper } = await mountHome('/bounties', { attachTo: document.body })
      await flushPromises()

      expect(Element.prototype.scrollIntoView).toHaveBeenCalledWith({ behavior: 'smooth', block: 'start' })
      wrapper.unmount()
    })

    it('stays at the top when opened at the root', async () => {
      const { wrapper } = await mountHome('/', { attachTo: document.body })
      await flushPromises()

      expect(Element.prototype.scrollIntoView).not.toHaveBeenCalled()
      wrapper.unmount()
    })
  })
})
