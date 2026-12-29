export const POLL_MILLIS = 10_000
export const OVERDUE_MILLIS = 10 * 60_000
export const FORGET_MILLIS = 60 * 60_000
export const CLOSED_SHOWN_MILLIS = 15 * 60_000

export function sameUtxo(one, other) {
  return Boolean(one && other) && one.txHash === other.txHash && one.outputIndex === other.outputIndex
}

export function lockSubmitted(lock, now) {
  return { kind: 'lock', submittedAt: now, ...lock }
}

export function spendSubmitted(spend, now) {
  return { submittedAt: now, ...spend }
}

export function claimPaidByCheck(outcome, bounty, openBounties) {
  const claims = outcome?.claimed ?? []
  const waitingOnTheSameFeed = openBounties.filter((other) => other.feedName === bounty?.feedName)
  if (!bounty || claims.length !== 1 || waitingOnTheSameFeed.length !== 1) {
    return null
  }
  return { kind: 'claim', transactionId: claims[0].transactionId, utxo: bounty.utxo }
}

export function isOverdue(entry, now) {
  return now - entry.submittedAt >= OVERDUE_MILLIS
}

export function spendOn(bounty, pending) {
  return pending.find((entry) => entry.kind !== 'lock' && sameUtxo(entry.utxo, bounty.utxo)) ?? null
}

function landed(entry, current) {
  if (entry.kind === 'lock') {
    return current.some((bounty) => bounty.utxo?.txHash === entry.transactionId)
  }
  return !current.some((bounty) => sameUtxo(bounty.utxo, entry.utxo))
}

function howItClosed(bounty, ours, now) {
  if (ours) {
    return { kind: ours.kind === 'refund' ? 'refunded' : 'paid', transactionId: ours.transactionId }
  }
  return { kind: now > Number(bounty.deadline) ? 'refunded' : 'paid', transactionId: null }
}

export function reconcile(state, previous, current, now) {
  const gone = previous.filter((bounty) => !current.some((still) => sameUtxo(still.utxo, bounty.utxo)))
  const newlyClosed = gone.map((bounty) => ({
    bounty,
    closedAt: now,
    ...howItClosed(bounty, spendOn(bounty, state.pending), now)
  }))
  return {
    pending: state.pending.filter((entry) => !landed(entry, current) && now - entry.submittedAt < FORGET_MILLIS),
    closed: [...newlyClosed, ...state.closed].filter((entry) => now - entry.closedAt < CLOSED_SHOWN_MILLIS)
  }
}
