import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import OpenBounties from '../src/components/OpenBounties.vue'

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
}

const OPEN = {
  utxo: { txHash: 'aa'.repeat(32), outputIndex: 0 },
  lovelace: '5000000',
  funderKeyHash: 'cbf1187a',
  feedPolicyId: '78d168b7',
  feedName: 'testsuite:acceptance',
  subjectHex: 'a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4',
  required: 'pass',
  deadline: 1798419877000,
  openedAt: 1798400000000,
  expired: false
}

function mountBoard(props = {}) {
  return mount(OpenBounties, { props: { bounties: [OPEN], ...props }, global: { stubs } })
}

describe('OpenBounties', () => {
  it('shows a bounty with its feed, payout condition and reward in ada', () => {
    const text = mountBoard().text()

    expect(text).toContain('testsuite:acceptance')
    expect(text).toContain('pass')
    expect(text).toContain('5 ADA')
  })

  it('shortens a subject rather than spilling 40 hex characters across the row', () => {
    const text = mountBoard().text()

    expect(text).not.toContain('a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4')
    expect(text).toContain('a1b2c3d4')
  })

  it('marks a bounty past its deadline as expired', () => {
    expect(mountBoard({ bounties: [{ ...OPEN, expired: true }] }).text()).toContain('expired')
  })

  it('emits the bounty that was selected', async () => {
    const wrapper = mountBoard()

    await wrapper.findAll('button').at(-1).trigger('click')

    expect(wrapper.emitted('select')[0][0].utxo.txHash).toBe(OPEN.utxo.txHash)
  })

  it('shows the selected row as selected', () => {
    expect(mountBoard({ selected: OPEN }).text()).toContain('Selected')
  })

  it('says where bounties will appear when there are none, rather than showing an empty table', () => {
    expect(mountBoard({ bounties: [] }).text()).toContain('Nothing is locked here yet')
  })

  it('surfaces a listing failure instead of pretending the board is empty', () => {
    const text = mountBoard({ bounties: [], error: 'Koios is down' }).text()

    expect(text).toContain('Koios is down')
    expect(text).not.toContain('Nothing is locked here yet')
  })

  it('asks the board to reload when refresh is pressed', async () => {
    const wrapper = mountBoard({ bounties: [] })

    await wrapper.find('button').trigger('click')

    expect(wrapper.emitted('refresh')).toHaveLength(1)
  })

  const NOW = 1798477500000

  const PENDING_LOCK = {
    kind: 'lock', transactionId: 'lock-tx', submittedAt: NOW - 30000, lovelace: 50000000,
    feedName: 'testsuite:attest:cucumber', subjectHex: '3635', required: 'pass', deadline: NOW + 3600000
  }

  it('shows a lock the chain has not indexed yet, instead of an empty board', () => {
    const text = mountBoard({ bounties: [], pending: [PENDING_LOCK], now: NOW }).text()

    expect(text).toContain('testsuite:attest:cucumber')
    expect(text).toContain('50 ADA')
    expect(text).toContain('Waiting for the chain')
    expect(text).toContain('watching the chain')
    expect(text).not.toContain('Nothing is locked here yet')
  })

  it('offers nothing to select on a lock that has not landed', () => {
    const wrapper = mountBoard({ bounties: [], pending: [PENDING_LOCK], now: NOW })

    expect(wrapper.text()).not.toContain('Select')
  })

  it('says when a lock is taking longer than it should', () => {
    const text = mountBoard({ bounties: [], pending: [PENDING_LOCK], now: NOW + 11 * 60000 }).text()

    expect(text).toContain('Still not on chain after 10 minutes')
  })

  it('marks a bounty whose claim was submitted, and will not let it be selected again', () => {
    const claim = { kind: 'claim', transactionId: 'claim-tx', submittedAt: NOW, utxo: OPEN.utxo }
    const wrapper = mountBoard({ pending: [claim], now: NOW })

    expect(wrapper.text()).toContain('Claim submitted')
    expect(wrapper.text()).not.toContain('Select')
  })

  it('marks a submitted refund as a refund', () => {
    const refund = { kind: 'refund', transactionId: 'refund-tx', submittedAt: NOW, utxo: OPEN.utxo }

    expect(mountBoard({ pending: [refund], now: NOW }).text()).toContain('Refund submitted')
  })

  it('shows a bounty that left the board as paid out, so it does not just vanish', () => {
    const closed = [{ bounty: OPEN, kind: 'paid', transactionId: null, closedAt: NOW }]
    const text = mountBoard({ bounties: [], closed, now: NOW }).text()

    expect(text).toContain('Paid out')
    expect(text).not.toContain('Nothing is locked here yet')
  })

  it('shows a refunded bounty as refunded', () => {
    const closed = [{ bounty: OPEN, kind: 'refunded', transactionId: 'refund-tx', closedAt: NOW }]

    expect(mountBoard({ bounties: [], closed, now: NOW }).text()).toContain('Refunded')
  })

  it('keeps the table up while it reloads, so polling does not make it flicker', () => {
    const text = mountBoard({ loading: true }).text()

    expect(text).toContain('testsuite:acceptance')
    expect(text).not.toContain('Reading the escrow address')
  })

  it('says it is reading only when there is nothing to show yet', () => {
    expect(mountBoard({ bounties: [], loading: true }).text()).toContain('Reading the escrow address')
  })

  const WORK_ITEM = {
    id: '917267905328938830',
    ref: 'github:trevorism/attest#42',
    title: 'Retry a refused claim',
    url: 'https://github.com/trevorism/attest/issues/42'
  }

  const WORK_BOUNTY = {
    ...OPEN,
    feedName: 'work:917267905328938830',
    subjectHex: '393137323637393035333238393338383330',
    required: 'resolved',
    workItem: WORK_ITEM
  }

  it('names a work bounty by its issue, linked, instead of an opaque feed and subject', () => {
    const wrapper = mountBoard({ bounties: [WORK_BOUNTY] })
    const link = wrapper.find('tbody a')

    expect(link.text()).toBe('Retry a refused claim')
    expect(link.attributes('href')).toBe(WORK_ITEM.url)
    expect(wrapper.text()).toContain('github:trevorism/attest#42')
    expect(wrapper.text()).not.toContain('39313732')
  })

  it('names a pending work lock by its issue too', () => {
    const lock = {
      kind: 'lock', transactionId: 'lock-tx', submittedAt: NOW, lovelace: 25000000, feedName: WORK_ITEM.ref,
      subjectHex: '', required: 'resolved', deadline: NOW + 3600000, workItem: WORK_ITEM
    }

    expect(mountBoard({ bounties: [], pending: [lock], now: NOW }).text()).toContain('Retry a refused claim')
  })

  it('names a paid work bounty by its issue once it leaves the board', () => {
    const closed = [{ bounty: WORK_BOUNTY, kind: 'paid', transactionId: null, closedAt: NOW }]

    expect(mountBoard({ bounties: [], closed, now: NOW }).text()).toContain('Retry a refused claim')
  })

  it('falls back to the feed when docket could not describe the item', () => {
    const text = mountBoard({ bounties: [{ ...WORK_BOUNTY, workItem: null }] }).text()

    expect(text).toContain('work:917267905328938830')
  })
})
