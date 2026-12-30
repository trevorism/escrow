import { describe, it, expect } from 'vitest'
import BountyList from '../src/components/BountyList.vue'
import { DAY, bounty, mountWith, workItem } from './support'

const NOW = Date.now()

async function mountList(props = {}) {
  const { wrapper } = await mountWith(BountyList, { props: { loaded: true, now: NOW, ...props } })
  return wrapper
}

describe('BountyList', () => {
  it('says it is reading the contract before the first answer', async () => {
    const wrapper = await mountList({ loaded: false })

    expect(wrapper.find('.empty').text()).toBe('Reading the escrow contract…')
  })

  it('invites the first funder when nothing is open', async () => {
    const wrapper = await mountList()

    expect(wrapper.find('.empty').text()).toContain('No bounties are open right now.')
    expect(wrapper.find('.empty a').attributes('href')).toBe('/fund')
  })

  it('lists the richest bounties first, expired ones last, each opening its own page', async () => {
    const small = bounty({ utxo: { txHash: 'small', outputIndex: 0 }, lovelace: 10_000_000 })
    const large = bounty({ utxo: { txHash: 'large', outputIndex: 1 }, lovelace: 90_000_000,
      workItem: workItem({ title: 'Big one', ref: 'github:trevorism/docket#5' }) })
    const expired = bounty({ utxo: { txHash: 'gone', outputIndex: 0 }, lovelace: 500_000_000, expired: true })

    const wrapper = await mountList({ bounties: [small, expired, large] })
    const rows = wrapper.findAll('.row.open')

    expect(rows.map((row) => row.find('.reward').text())).toEqual(['90 ADA', '10 ADA', '500 ADA'])
    expect(rows[0].find('a').attributes('href')).toBe('/bounty/large/1')
    expect(rows[0].find('.title').text()).toBe('Big one')
    expect(rows[0].find('.where').text()).toBe('trevorism/docket#5')
    expect(rows[2].find('.status').text()).toBe('Expired')
  })

  it('says how long a bounty has left', async () => {
    const wrapper = await mountList({ bounties: [bounty({ deadline: NOW + 3 * DAY + 1000 })] })

    expect(wrapper.find('.row.open .status').text()).toBe('3 days left')
  })

  it('describes a bounty that is not on a work item by what pays it', async () => {
    const suite = bounty({ feedName: 'testsuite:attest:cucumber', required: 'pass', workItem: undefined })

    const wrapper = await mountList({ bounties: [suite] })

    expect(wrapper.find('.title').text()).toBe('testsuite:attest:cucumber')
    expect(wrapper.find('.where').text()).toBe('pays when testsuite:attest:cucumber reports pass')
  })

  it('shows a lock that has not reached the chain yet', async () => {
    const lock = { kind: 'lock', transactionId: 'lock-tx', submittedAt: NOW, lovelace: 25_000_000, workItem: workItem() }

    const wrapper = await mountList({ pending: [lock] })

    expect(wrapper.find('.row.locking').text()).toContain('25 ADA')
    expect(wrapper.find('.row.locking').text()).toContain('Locking…')
    expect(wrapper.find('.row.locking a').attributes('href')).toBe('https://preprod.cardanoscan.io/transaction/lock-tx')
    expect(wrapper.find('.watching').exists()).toBe(true)
  })

  it('says a payout is on its way while its transaction is pending', async () => {
    const open = bounty()
    const claim = { kind: 'claim', transactionId: 'claim-tx', submittedAt: NOW, utxo: open.utxo }

    const wrapper = await mountList({ bounties: [open], pending: [claim] })

    expect(wrapper.find('.row.open .status').text()).toBe('Payout on its way')
  })

  it('keeps a bounty that just closed on the board, saying how it closed', async () => {
    const closed = [
      { bounty: bounty(), kind: 'paid', transactionId: 'claim-tx', closedAt: NOW },
      { bounty: bounty({ utxo: { txHash: 'bb', outputIndex: 0 } }), kind: 'refunded', transactionId: null, closedAt: NOW }
    ]

    const wrapper = await mountList({ closed })

    expect(wrapper.findAll('.row.closed .status').map((status) => status.text())).toEqual(['Paid out transaction', 'Refunded'])
  })

  it('reloads on request and reports a board it could not read', async () => {
    const wrapper = await mountList({ error: 'Koios is down' })

    await wrapper.find('.refresh').trigger('click')

    expect(wrapper.emitted('refresh')).toHaveLength(1)
    expect(wrapper.find('.problem').text()).toBe('Koios is down')
  })
})
