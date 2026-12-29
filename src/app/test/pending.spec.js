import { describe, it, expect } from 'vitest'
import {
  claimPaidByCheck,
  CLOSED_SHOWN_MILLIS,
  FORGET_MILLIS,
  OVERDUE_MILLIS,
  isOverdue,
  lockSubmitted,
  reconcile,
  spendOn,
  spendSubmitted
} from '../src/pending'

const T0 = 1798477500000
const DEADLINE = T0 + 3 * 3600000

function bounty(txHash, overrides = {}) {
  return {
    utxo: { txHash, outputIndex: 0 },
    feedName: 'testsuite:attest:cucumber',
    subjectHex: '3635',
    required: 'pass',
    lovelace: 50000000,
    deadline: DEADLINE,
    ...overrides
  }
}

const LOCK = { transactionId: 'lock-tx', lovelace: 50000000, feedName: 'testsuite:attest:cucumber',
  subjectHex: '3635', required: 'pass', deadline: DEADLINE }

const empty = { pending: [], closed: [] }

describe('pending', () => {
  it('keeps a lock pending until the board lists the bounty it created', () => {
    const state = { pending: [lockSubmitted(LOCK, T0)], closed: [] }

    const notYet = reconcile(state, [], [], T0 + 10000)
    const landed = reconcile(notYet, [], [bounty('lock-tx')], T0 + 20000)

    expect(notYet.pending).toHaveLength(1)
    expect(landed.pending).toHaveLength(0)
  })

  it('keeps a claim pending until the bounty it spent leaves the board', () => {
    const open = bounty('lock-tx')
    const state = { pending: [spendSubmitted({ kind: 'claim', transactionId: 'claim-tx', utxo: open.utxo }, T0)], closed: [] }

    expect(reconcile(state, [open], [open], T0 + 10000).pending).toHaveLength(1)
    expect(reconcile(state, [open], [], T0 + 20000).pending).toHaveLength(0)
  })

  it('reads a bounty that left before its deadline as paid out, because only a claim can spend it then', () => {
    const gone = reconcile(empty, [bounty('lock-tx')], [], DEADLINE - 1)

    expect(gone.closed[0].kind).toBe('paid')
    expect(gone.closed[0].transactionId).toBeNull()
  })

  it('reads a bounty that left after its deadline as refunded, because a claim can no longer spend it', () => {
    expect(reconcile(empty, [bounty('lock-tx')], [], DEADLINE + 1).closed[0].kind).toBe('refunded')
  })

  it('names the transaction when the spend was ours', () => {
    const open = bounty('lock-tx')
    const state = { pending: [spendSubmitted({ kind: 'refund', transactionId: 'refund-tx', utxo: open.utxo }, T0)], closed: [] }

    const gone = reconcile(state, [open], [], DEADLINE - 1)

    expect(gone.closed[0].kind).toBe('refunded')
    expect(gone.closed[0].transactionId).toBe('refund-tx')
  })

  it('reports nothing as closed on the first read, when there was nothing before it', () => {
    expect(reconcile(empty, [], [bounty('a'), bounty('b')], T0).closed).toHaveLength(0)
  })

  it('leaves bounties that are still open alone', () => {
    expect(reconcile(empty, [bounty('a'), bounty('b')], [bounty('a')], T0).closed.map((c) => c.bounty.utxo.txHash))
      .toEqual(['b'])
  })

  it('stops waiting on a transaction after an hour, rather than forever', () => {
    const state = { pending: [lockSubmitted(LOCK, T0)], closed: [] }

    expect(reconcile(state, [], [], T0 + FORGET_MILLIS - 1).pending).toHaveLength(1)
    expect(reconcile(state, [], [], T0 + FORGET_MILLIS).pending).toHaveLength(0)
  })

  it('shows a closed bounty for a while and then lets it go', () => {
    const gone = reconcile(empty, [bounty('a')], [], T0)

    expect(reconcile(gone, [], [], T0 + CLOSED_SHOWN_MILLIS - 1).closed).toHaveLength(1)
    expect(reconcile(gone, [], [], T0 + CLOSED_SHOWN_MILLIS).closed).toHaveLength(0)
  })

  it('calls a transaction overdue after ten minutes', () => {
    const entry = lockSubmitted(LOCK, T0)

    expect(isOverdue(entry, T0 + OVERDUE_MILLIS - 1)).toBe(false)
    expect(isOverdue(entry, T0 + OVERDUE_MILLIS)).toBe(true)
  })

  it('finds the spend waiting on a bounty, and ignores locks', () => {
    const open = bounty('a')
    const pending = [lockSubmitted(LOCK, T0), spendSubmitted({ kind: 'claim', transactionId: 'c', utxo: open.utxo }, T0)]

    expect(spendOn(open, pending).transactionId).toBe('c')
    expect(spendOn(bounty('other'), pending)).toBeNull()
  })

  it('follows a bounty the oracle swept: waiting, then open, then paid out', () => {
    let state = { pending: [lockSubmitted(LOCK, T0)], closed: [] }
    let previous = []

    const step = (current, at) => {
      state = reconcile(state, previous, current, at)
      previous = current
    }

    step([], T0 + 5000)
    expect(state.pending).toHaveLength(1)

    step([bounty('lock-tx')], T0 + 60000)
    expect(state.pending).toHaveLength(0)
    expect(state.closed).toHaveLength(0)

    step([], T0 + 900000)
    expect(state.closed).toHaveLength(1)
    expect(state.closed[0].kind).toBe('paid')
  })

  it('reads a check that made one claim as the claim of the only bounty waiting on that item', () => {
    const work = bounty('aa', { feedName: 'work:4959409489843342312' })

    expect(claimPaidByCheck({ claimed: [{ transactionId: 'pay-tx' }] }, work, [work, bounty('bb')]))
      .toEqual({ kind: 'claim', transactionId: 'pay-tx', utxo: work.utxo })
  })

  it('claims nothing for a bounty when another bounty waits on the same item, since either could have been paid', () => {
    const work = bounty('aa', { feedName: 'work:4959409489843342312' })
    const alongside = bounty('bb', { feedName: 'work:4959409489843342312' })

    expect(claimPaidByCheck({ claimed: [{ transactionId: 'pay-tx' }] }, work, [work, alongside])).toBe(null)
  })

  it('claims nothing when the check paid nobody, or paid more than one', () => {
    const work = bounty('aa', { feedName: 'work:4959409489843342312' })

    expect(claimPaidByCheck({ claimed: [] }, work, [work])).toBe(null)
    expect(claimPaidByCheck({ declined: ['not resolved'] }, work, [work])).toBe(null)
    expect(claimPaidByCheck({ claimed: [{ transactionId: 'one' }, { transactionId: 'two' }] }, work, [work])).toBe(null)
    expect(claimPaidByCheck({ claimed: [{ transactionId: 'pay-tx' }] }, null, [work])).toBe(null)
  })
})
