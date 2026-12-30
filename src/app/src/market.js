import { inject, reactive } from 'vue'
import { fetchFeeds, fetchOpenBounties, fetchScript, reasonFor } from './bounties'
import { POLL_MILLIS, lockSubmitted, reconcile, sameUtxo, spendSubmitted } from './pending'

export const MARKET = Symbol('market')
export const BOARD_NETWORK = 'preprod'

export function createMarket(network = BOARD_NETWORK, clock = () => Date.now()) {
  const state = reactive({
    network,
    bounties: [],
    loaded: false,
    loading: false,
    error: '',
    pending: [],
    closed: [],
    now: clock(),
    script: null,
    terms: null,
    termsError: '',
    wallet: null
  })
  let poller = null
  let termsRequest = null
  let reading = null

  function keepPolling() {
    if (state.pending.length && !poller) {
      poller = setInterval(load, POLL_MILLIS)
    } else if (!state.pending.length && poller) {
      stop()
    }
  }

  function load() {
    reading ??= read().finally(() => (reading = null))
    return reading
  }

  async function read() {
    state.loading = true
    state.error = ''
    try {
      const previous = state.bounties
      const current = await fetchOpenBounties(state.network)
      state.now = clock()
      const settled = reconcile({ pending: state.pending, closed: state.closed }, previous, current, state.now)
      state.pending = settled.pending
      state.closed = settled.closed
      state.bounties = current
      state.loaded = true
    } catch (e) {
      state.error = reasonFor(e)
    } finally {
      state.loading = false
      keepPolling()
    }
  }

  function loadTerms() {
    termsRequest ??= Promise.all([
      fetchScript(state.network)
        .then((script) => (state.script = script))
        .catch(() => null),
      fetchFeeds(state.network)
        .then((terms) => (state.terms = terms))
        .catch((e) => (state.termsError = reasonFor(e)))
    ])
    return termsRequest
  }

  function locked(lock) {
    state.pending = [...state.pending, lockSubmitted(lock, clock())]
    return load()
  }

  function spent(spend) {
    state.pending = [...state.pending, spendSubmitted(spend, clock())]
    return load()
  }

  function matches(utxo, txHash, index) {
    return utxo?.txHash === txHash && (index === undefined || index === '' || utxo.outputIndex === Number(index))
  }

  function find(txHash, index) {
    return state.bounties.find((bounty) => matches(bounty.utxo, txHash, index)) ?? null
  }

  function closedEntry(txHash, index) {
    return state.closed.find((entry) => matches(entry.bounty.utxo, txHash, index)) ?? null
  }

  function pendingLock(txHash) {
    return state.pending.find((entry) => entry.kind === 'lock' && entry.transactionId === txHash) ?? null
  }

  function spendingOn(bounty) {
    return state.pending.find((entry) => entry.kind !== 'lock' && sameUtxo(entry.utxo, bounty?.utxo)) ?? null
  }

  function connected(wallet) {
    state.wallet = wallet
  }

  function forgetWallet() {
    state.wallet = null
  }

  function stop() {
    clearInterval(poller)
    poller = null
  }

  return {
    state, load, loadTerms, locked, spent, find, closedEntry, pendingLock, spendingOn, connected, forgetWallet, stop
  }
}

export function useMarket() {
  return inject(MARKET)
}
