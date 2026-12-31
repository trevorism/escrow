import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import BountyView from '../src/views/BountyView.vue'
import { createMarket } from '../src/market'
import { fetchOpenBounties, fetchWorkResolution } from '../src/bounties'
import { DAY, ITEM_ID, bounty, mountWith, workItem } from './support'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, fetchOpenBounties: vi.fn(), fetchWorkResolution: vi.fn() }
})

const NOW = Date.UTC(2026, 11, 30, 12)
const OPEN = bounty({ deadline: NOW + 12 * DAY, openedAt: NOW - DAY })
const MERGED = {
  resolved: true,
  resolvedAt: NOW - 3_600_000,
  contribution: { ref: 'github:trevorism/attest/pull/43', url: 'https://github.com/trevorism/attest/pull/43' }
}
const SolvePanel = { name: 'SolvePanel', props: ['item', 'network'], template: '<div class="solve-stub">{{ item.ref }}</div>' }
const CheckNow = {
  name: 'CheckNow',
  props: ['network', 'itemId'],
  emits: ['checked'],
  template: '<div class="check-stub">{{ itemId }} on {{ network }}</div>'
}
const ReclaimPanel = { name: 'ReclaimPanel', props: ['bounty', 'network'], template: '<div class="reclaim-stub" />' }

let market

async function showBounty(txHash = 'aa11', index = '0') {
  const { wrapper } = await mountWith(BountyView, {
    market,
    path: `/bounty/${txHash}/${index}`,
    props: { txHash, index },
    extraStubs: { SolvePanel, CheckNow, ReclaimPanel }
  })
  await flushPromises()
  return wrapper
}

function steps(wrapper) {
  return wrapper.findAll('.progress li').map((step) => step.findAll('p').map((line) => line.text()).join(' '))
}

beforeEach(() => {
  market = createMarket('preprod', () => NOW)
  market.state.loaded = true
  market.state.bounties = [OPEN]
  fetchOpenBounties.mockReset()
  fetchWorkResolution.mockReset()
  fetchOpenBounties.mockResolvedValue([OPEN])
  fetchWorkResolution.mockResolvedValue({ resolved: false })
})

afterEach(() => {
  market.stop()
})

describe('BountyView', () => {
  it('lays out an open bounty for whoever wants to solve it', async () => {
    const wrapper = await showBounty()

    expect(wrapper.find('.reward').text()).toBe('50 ADA')
    expect(wrapper.find('.status').text()).toBe('12 days left')
    expect(wrapper.find('.title').text()).toBe('Retry a refused claim')
    expect(wrapper.find('.issue-link').attributes('href')).toBe('https://github.com/trevorism/attest/issues/42')
    expect(wrapper.find('.issue-link').text()).toBe('trevorism/attest#42 on GitHub ↗')
    expect(wrapper.find('.solve-stub').text()).toBe('github:trevorism/attest#42')
    expect(wrapper.find('.check-stub').text()).toBe(`${ITEM_ID} on preprod`)
    expect(fetchWorkResolution).toHaveBeenCalledWith(ITEM_ID)
  })

  it('charts the bounty from funded to paid', async () => {
    const wrapper = await showBounty()

    expect(steps(wrapper)).toEqual([
      expect.stringMatching(/^✓ Funded\s+Locked /),
      '○ Solved A merged pull request closes the issue',
      '○ Paid The contract pays the author'
    ])
  })

  it('finds the bounty from its transaction alone', async () => {
    const wrapper = await showBounty('aa11', '')

    expect(wrapper.find('.reward').text()).toBe('50 ADA')
  })

  it('names the merged pull request once the oracle has seen it', async () => {
    fetchWorkResolution.mockResolvedValue(MERGED)

    const wrapper = await showBounty()

    expect(wrapper.find('.status').text()).toBe('Solved, paying out')
    expect(wrapper.find('.solved a').attributes('href')).toBe('https://github.com/trevorism/attest/pull/43')
    expect(wrapper.find('.solved').text()).toContain('Solved by trevorism/attest#43')
    expect(wrapper.find('.solve-stub').exists()).toBe(false)
    expect(wrapper.find('.check-stub').exists()).toBe(true)
    expect(steps(wrapper)[1]).toBe('✓ Solved By trevorism/attest#43')
  })

  it('treats an unreadable resolution as unsolved', async () => {
    fetchWorkResolution.mockRejectedValue(new Error('docket is down'))

    const wrapper = await showBounty()

    expect(wrapper.find('.solve-stub').exists()).toBe(true)
  })

  it('hands an expired bounty back to its funder', async () => {
    const expired = bounty({ expired: true, deadline: NOW - DAY })
    market.state.bounties = [expired]

    const wrapper = await showBounty()

    expect(wrapper.find('.status').text()).toBe('Expired')
    expect(wrapper.find('.reclaim-stub').exists()).toBe(true)
    expect(wrapper.find('.solve-stub').exists()).toBe(false)
    expect(wrapper.find('.check-stub').exists()).toBe(false)
  })

  it('follows a payout that has been submitted', async () => {
    market.state.pending = [{ kind: 'claim', transactionId: 'claim-tx', utxo: OPEN.utxo, submittedAt: NOW }]

    const wrapper = await showBounty()

    expect(wrapper.find('.status').text()).toBe('Payout on its way')
    expect(wrapper.find('.spending').text()).toContain('The payout has been submitted')
    expect(wrapper.find('.spending a').attributes('href')).toContain('claim-tx')
    expect(steps(wrapper)[2]).toBe('○ Paid Payout on its way')
    expect(wrapper.find('.solve-stub').exists()).toBe(false)
  })

  it('follows a refund that has been submitted', async () => {
    market.state.pending = [{ kind: 'refund', transactionId: 'refund-tx', utxo: OPEN.utxo, submittedAt: NOW }]

    const wrapper = await showBounty()

    expect(wrapper.find('.status').text()).toBe('Refund on its way')
    expect(wrapper.find('.spending').text()).toContain('The refund has been submitted')
  })

  it('records how a bounty that left the contract was settled', async () => {
    market.state.bounties = []
    market.state.closed = [{ bounty: OPEN, kind: 'paid', transactionId: 'claim-tx', closedAt: NOW }]

    const wrapper = await showBounty()

    expect(wrapper.find('.status').text()).toBe('Paid out')
    expect(wrapper.find('.closed').text()).toContain('The reward was paid to the solver.')
    expect(wrapper.find('.closed a').attributes('href')).toContain('claim-tx')
    expect(steps(wrapper)[2]).toMatch(/^✓ Paid/)
    expect(wrapper.find('.chain').exists()).toBe(false)
  })

  it('records a refund the same way', async () => {
    market.state.bounties = []
    market.state.closed = [{ bounty: OPEN, kind: 'refunded', transactionId: null, closedAt: NOW }]

    const wrapper = await showBounty()

    expect(wrapper.find('.status').text()).toBe('Refunded')
    expect(wrapper.find('.closed').text()).toBe('The reward went back to its funder.')
  })

  it('waits for a lock that has not reached the chain yet', async () => {
    market.state.bounties = []
    market.state.pending = [
      { kind: 'lock', transactionId: 'lock-tx', lovelace: 25_000_000, feedName: OPEN.feedName, workItem: workItem(), submittedAt: NOW }
    ]

    const wrapper = await showBounty('lock-tx', '')

    expect(wrapper.find('.status').text()).toBe('Locking')
    expect(wrapper.find('.reward').text()).toBe('25 ADA')
    expect(wrapper.find('.title').text()).toBe('Retry a refused claim')
    expect(wrapper.find('.locking a').attributes('href')).toContain('lock-tx')
    expect(steps(wrapper)[0]).toMatch(/^○ Funded/)
    expect(fetchWorkResolution).not.toHaveBeenCalled()
  })

  it('says so when nothing is locked at that output', async () => {
    const wrapper = await showBounty('ff99', '1')

    expect(wrapper.find('.missing h1').text()).toBe('This bounty is not open')
    expect(wrapper.find('.missing a').attributes('href')).toContain('ff99')
  })

  it('reads the chain before calling a bounty missing', async () => {
    market.state.loaded = false
    market.state.bounties = []

    const wrapper = await showBounty()

    expect(wrapper.find('.reading').exists()).toBe(true)
    expect(wrapper.find('.missing').exists()).toBe(false)
  })

  it('explains a bounty that a data feed settles', async () => {
    market.state.bounties = [bounty({ feedName: 'btc-usd', required: 'above 100000', workItem: null })]

    const wrapper = await showBounty()

    expect(wrapper.find('.title').text()).toBe('btc-usd')
    expect(wrapper.find('.feed').text()).toBe(
      'This bounty pays when the btc-usd feed reports above 100000. The oracle settles it on its own.'
    )
    expect(wrapper.find('.check-stub').exists()).toBe(false)
  })

  it('shows where the reward sits on chain', async () => {
    const wrapper = await showBounty()

    expect(wrapper.find('.chain').text()).toContain('aa11#0')
    expect(wrapper.find('.chain').text()).toContain(OPEN.funderKeyHash)
  })

  it('offers a badge to paste on the issue, linking back to this page', async () => {
    const wrapper = await showBounty()

    const markdown = wrapper.find('.issue-badge .markdown').text()
    expect(markdown).toContain(`/api/work/item/${ITEM_ID}/badge.svg?network=preprod`)
    expect(markdown).toContain('/bounty/aa11/0)')
  })

  it('offers no badge for a bounty on a data feed', async () => {
    market.state.bounties = [bounty({ feedName: 'btc-usd', required: 'above 100000', workItem: null })]

    const wrapper = await showBounty()

    expect(wrapper.find('.issue-badge').exists()).toBe(false)
  })

  it('follows the payout a check set off', async () => {
    const wrapper = await showBounty()
    fetchWorkResolution.mockResolvedValue(MERGED)

    wrapper.findComponent({ name: 'CheckNow' }).vm.$emit('checked', { claimed: [{ transactionId: 'claim-tx' }] })
    await flushPromises()

    expect(market.spendingOn(OPEN)).toMatchObject({ kind: 'claim', transactionId: 'claim-tx' })
    expect(wrapper.find('.status').text()).toBe('Payout on its way')
    expect(fetchWorkResolution).toHaveBeenCalledTimes(2)
  })

  it('rereads the board when a check paid nothing', async () => {
    const wrapper = await showBounty()

    wrapper.findComponent({ name: 'CheckNow' }).vm.$emit('checked', { claimed: [] })
    await flushPromises()

    expect(fetchOpenBounties).toHaveBeenCalledWith('preprod')
    expect(market.state.pending).toEqual([])
    expect(fetchWorkResolution).toHaveBeenCalledTimes(2)
  })
})
