import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { createMarket } from '../src/market'
import { fetchFeeds, fetchOpenBounties, fetchScript } from '../src/bounties'
import { POLL_MILLIS } from '../src/pending'
import { LOCK_TX, bounty } from './fixtures'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, fetchOpenBounties: vi.fn(), fetchScript: vi.fn(), fetchFeeds: vi.fn() }
})

const OPEN = bounty()
const LOCK = { transactionId: 'lock-tx', lovelace: 25_000_000, feedName: 'work:1', required: 'resolved', deadline: 1 }

let market

beforeEach(() => {
  fetchOpenBounties.mockReset()
  fetchScript.mockReset()
  fetchFeeds.mockReset()
  fetchOpenBounties.mockResolvedValue([OPEN])
  market = createMarket()
})

afterEach(() => {
  market.stop()
  vi.useRealTimers()
})

describe('the market', () => {
  it('reads the open bounties of its network from the chain', async () => {
    expect(market.state.loaded).toBe(false)

    await market.load()

    expect(fetchOpenBounties).toHaveBeenCalledWith('preprod')
    expect(market.state.bounties).toEqual([OPEN])
    expect(market.state.loaded).toBe(true)
    expect(market.state.loading).toBe(false)
  })

  it('says why the board could not be read', async () => {
    fetchOpenBounties.mockRejectedValue({ response: { data: { message: 'Koios is down' } } })

    await market.load()

    expect(market.state.error).toBe('Koios is down')
    expect(market.state.loaded).toBe(false)
  })

  it('finds a bounty by the output that holds it, or by its transaction alone', async () => {
    await market.load()

    expect(market.find(LOCK_TX, '0')).toEqual(OPEN)
    expect(market.find(LOCK_TX, '')).toEqual(OPEN)
    expect(market.find(LOCK_TX)).toEqual(OPEN)
    expect(market.find(LOCK_TX, '1')).toBe(null)
    expect(market.find('bb22', '0')).toBe(null)
  })

  it('watches the chain until a lock lands, then stops asking', async () => {
    vi.useFakeTimers()
    fetchOpenBounties.mockResolvedValue([])

    await market.locked(LOCK)
    expect(market.pendingLock('lock-tx').lovelace).toBe(25_000_000)

    fetchOpenBounties.mockResolvedValue([bounty({ utxo: { txHash: 'lock-tx', outputIndex: 0 } })])
    await vi.advanceTimersByTimeAsync(POLL_MILLIS)
    expect(market.pendingLock('lock-tx')).toBe(null)

    const asked = fetchOpenBounties.mock.calls.length
    await vi.advanceTimersByTimeAsync(3 * POLL_MILLIS)
    expect(fetchOpenBounties.mock.calls.length).toBe(asked)
  })

  it('follows a payout until the bounty leaves the chain, then shows it as paid', async () => {
    vi.useFakeTimers()
    await market.load()

    await market.spent({ kind: 'claim', transactionId: 'claim-tx', utxo: OPEN.utxo })
    expect(market.spendingOn(OPEN).transactionId).toBe('claim-tx')

    fetchOpenBounties.mockResolvedValue([])
    await vi.advanceTimersByTimeAsync(POLL_MILLIS)

    expect(market.spendingOn(OPEN)).toBe(null)
    expect(market.closedEntry(LOCK_TX, '0')).toMatchObject({ kind: 'paid', transactionId: 'claim-tx' })
  })

  it('reads the contract and the oracle terms once, however often it is asked', async () => {
    fetchScript.mockResolvedValue({ address: 'addr_test1w', scriptHash: '224d' })
    fetchFeeds.mockResolvedValue({ feedPolicyId: '1dc1' })

    await Promise.all([market.loadTerms(), market.loadTerms()])

    expect(fetchScript).toHaveBeenCalledTimes(1)
    expect(fetchFeeds).toHaveBeenCalledTimes(1)
    expect(market.state.script.scriptHash).toBe('224d')
    expect(market.state.terms.feedPolicyId).toBe('1dc1')
  })

  it('keeps going when the oracle terms cannot be read, and says why', async () => {
    fetchScript.mockRejectedValue(new Error('down'))
    fetchFeeds.mockRejectedValue(new Error('attest is unreachable'))

    await market.loadTerms()

    expect(market.state.script).toBe(null)
    expect(market.state.termsError).toBe('attest is unreachable')
  })

  it('records a bounty that left the contract once, however many reads see it go', async () => {
    await market.load()
    fetchOpenBounties.mockResolvedValue([])

    await Promise.all([market.load(), market.load()])

    expect(market.state.closed).toHaveLength(1)
    expect(fetchOpenBounties).toHaveBeenCalledTimes(2)
  })

  it('forgets the wallet when asked, so another can be connected', () => {
    market.connected({ label: 'Lace', address: 'addr_test1me' })

    market.forgetWallet()

    expect(market.state.wallet).toBe(null)
  })

  it('remembers the connected wallet for every page', () => {
    market.connected({ label: 'Lace', address: 'addr_test1me' })

    expect(market.state.wallet.address).toBe('addr_test1me')
  })
})
