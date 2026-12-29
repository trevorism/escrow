import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import BountyBoard from '../src/components/BountyBoard.vue'
import { fetchScript, fetchOpenBounties } from '../src/bounties'
import { POLL_MILLIS } from '../src/pending'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, fetchScript: vi.fn(), fetchOpenBounties: vi.fn() }
})

const passthrough = { template: '<div><slot /></div>' }
const stubs = {
  'va-card': passthrough,
  'va-card-title': passthrough,
  'va-card-content': passthrough,
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' },
  'wallet-connect': { template: '<div />', emits: ['connected'] },
  'lock-bounty': { template: '<div />', emits: ['locked'] },
  'bounty-action': { template: '<div />', emits: ['settled'] }
}

const LOCK = {
  transactionId: 'lock-tx', lovelace: 50000000, feedName: 'testsuite:attest:cucumber',
  subjectHex: '3635', required: 'pass', deadline: Date.now() + 3600000
}

const LANDED = {
  utxo: { txHash: 'lock-tx', outputIndex: 0 }, lovelace: 50000000, feedName: 'testsuite:attest:cucumber',
  subjectHex: '3635', required: 'pass', deadline: LOCK.deadline, openedAt: Date.now(), expired: false
}

async function connectedBoard() {
  const wrapper = mount(BountyBoard, { global: { stubs } })
  wrapper.vm.onConnected({ adapter: {}, address: 'addr_test1me', network: 'preprod' })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  vi.useFakeTimers()
  fetchScript.mockReset()
  fetchOpenBounties.mockReset()
  fetchScript.mockResolvedValue({ address: 'addr_test1script', scriptHash: 'ab' })
})

afterEach(() => {
  vi.useRealTimers()
})

describe('BountyBoard', () => {
  it('shows a lock straight away and keeps checking until the chain has it', async () => {
    fetchOpenBounties.mockResolvedValue([])
    const wrapper = await connectedBoard()

    wrapper.vm.onLocked(LOCK)
    await flushPromises()
    expect(wrapper.text()).toContain('Waiting for the chain')

    fetchOpenBounties.mockResolvedValue([LANDED])
    await vi.advanceTimersByTimeAsync(POLL_MILLIS)
    await flushPromises()

    expect(wrapper.text()).not.toContain('Waiting for the chain')
    expect(wrapper.text()).toContain('Select')
  })

  it('stops checking once nothing is waiting, so an idle board costs nothing', async () => {
    fetchOpenBounties.mockResolvedValue([])
    const wrapper = await connectedBoard()
    wrapper.vm.onLocked(LOCK)
    await flushPromises()
    fetchOpenBounties.mockResolvedValue([LANDED])
    await vi.advanceTimersByTimeAsync(POLL_MILLIS)
    await flushPromises()
    const callsOnceLanded = fetchOpenBounties.mock.calls.length

    await vi.advanceTimersByTimeAsync(POLL_MILLIS * 5)
    await flushPromises()

    expect(fetchOpenBounties.mock.calls.length).toBe(callsOnceLanded)
  })

  it('does not poll at all when nothing was submitted', async () => {
    fetchOpenBounties.mockResolvedValue([LANDED])
    await connectedBoard()
    const callsAfterConnect = fetchOpenBounties.mock.calls.length

    await vi.advanceTimersByTimeAsync(POLL_MILLIS * 3)

    expect(fetchOpenBounties.mock.calls.length).toBe(callsAfterConnect)
  })

  it('shows a bounty the oracle paid out instead of letting it vanish', async () => {
    fetchOpenBounties.mockResolvedValue([LANDED])
    const wrapper = await connectedBoard()

    fetchOpenBounties.mockResolvedValue([])
    await wrapper.vm.loadBounties()
    await flushPromises()

    expect(wrapper.text()).toContain('Paid out')
  })

  const WORK = {
    ...LANDED,
    utxo: { txHash: 'work-lock', outputIndex: 0 },
    feedName: 'work:4959409489843342312',
    required: 'resolved'
  }

  it('follows a check that paid out like a claim it submitted: waiting, then paid out, with the payout linked', async () => {
    fetchOpenBounties.mockResolvedValue([WORK])
    const wrapper = await connectedBoard()
    wrapper.vm.select(WORK)

    wrapper.vm.onChecked({ claimed: [{ transactionId: 'pay-tx', accepted: true }] })
    await flushPromises()
    expect(wrapper.text()).toContain('Claim submitted')

    fetchOpenBounties.mockResolvedValue([])
    await vi.advanceTimersByTimeAsync(POLL_MILLIS)
    await flushPromises()

    expect(wrapper.text()).toContain('Paid out')
    expect(wrapper.find('a[href$="/transaction/pay-tx"]').exists()).toBe(true)
  })

  it('only reads the board again after a check that paid nobody', async () => {
    fetchOpenBounties.mockResolvedValue([WORK])
    const wrapper = await connectedBoard()
    wrapper.vm.select(WORK)
    const readsBefore = fetchOpenBounties.mock.calls.length

    wrapper.vm.onChecked({ claimed: [], declined: ['not resolved yet'] })
    await flushPromises()

    expect(fetchOpenBounties.mock.calls.length).toBe(readsBefore + 1)
    expect(wrapper.text()).not.toContain('Claim submitted')
  })
})
