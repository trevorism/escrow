import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { createWebHashHistory } from 'vue-router'
import FundView from '../src/views/FundView.vue'
import { createMarket } from '../src/market'
import { dateOf, describeWorkItem, fetchOpenBounties, prepareLock, signAndSubmit } from '../src/bounties'
import { __auth } from '@trevorism/ui-auth'
import { DAY, PAYEE, mountWith, workItem } from './support'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, describeWorkItem: vi.fn(), fetchOpenBounties: vi.fn(), prepareLock: vi.fn(), signAndSubmit: vi.fn() }
})

vi.mock('@trevorism/ui-auth', async () => {
  const { ref } = await import('vue')
  const isAuthenticated = ref(false)
  const login = vi.fn()
  return { useAuth: () => ({ isAuthenticated, login }), __auth: { isAuthenticated, login } }
})

const NOW = Date.UTC(2026, 11, 30, 12)
const ISSUE = 'https://github.com/trevorism/attest/issues/42'
const ITEM = workItem()
const TERMS = {
  feedPolicyId: '1dc1',
  settlementFee: { feedPolicyId: '1dc1', costLovelace: 1_000_000, marginBasisPoints: 250, minimumLovelace: 2_000_000 },
  minBountyLovelace: 10_000_000,
  maxBountyLovelace: 1_000_000_000
}
const WalletConnect = { name: 'WalletConnect', template: '<div class="picker"><slot /></div>' }
const adapter = { sign: vi.fn(), coins: vi.fn() }
const WALLET_COINS = [{ txHash: 'e1'.repeat(32), outputIndex: 0 }, { txHash: 'e2'.repeat(32), outputIndex: 3 }]

let market
let writeText

async function openFund(path = '/fund', history) {
  const mounted = await mountWith(FundView, { market, path, history, extraStubs: { WalletConnect } })
  await flushPromises()
  return mounted
}

async function enterIssue(wrapper, value = ISSUE) {
  await wrapper.find('.issue-url input').setValue(value)
  await flushPromises()
}

async function choose(wrapper, section, label) {
  await wrapper.findAll(`.${section} .preset`).find((option) => option.text() === label).trigger('click')
}

function chosen(wrapper, section) {
  return wrapper
    .findAll(`.${section} .preset`)
    .filter((option) => option.classes('border-blue-600'))
    .map((option) => option.text())
}

function deferred() {
  let resolve
  const promise = new Promise((done) => (resolve = done))
  return { promise, resolve }
}

async function readyToLock(history) {
  __auth.isAuthenticated.value = true
  market.connected({ label: 'Lace', address: PAYEE, adapter })
  prepareLock.mockResolvedValue({ cborHex: '84a4' })
  signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'lock-tx' })
  adapter.coins.mockReset()
  adapter.coins.mockResolvedValue(WALLET_COINS)
  const mounted = await openFund('/fund', history)
  await enterIssue(mounted.wrapper)
  return mounted
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(NOW)
  market = createMarket()
  market.state.terms = TERMS
  __auth.isAuthenticated.value = false
  __auth.login.mockReset()
  describeWorkItem.mockReset()
  fetchOpenBounties.mockReset()
  prepareLock.mockReset()
  signAndSubmit.mockReset()
  describeWorkItem.mockResolvedValue(ITEM)
  fetchOpenBounties.mockResolvedValue([])
  writeText = vi.fn(() => Promise.resolve())
  Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
})

afterEach(() => {
  market.stop()
  vi.useRealTimers()
  delete navigator.clipboard
  window.history.replaceState(null, '', '/')
})

describe('FundView', () => {
  describe('the issue', () => {
    it('asks for an issue before anything else', async () => {
      const { wrapper } = await openFund()

      expect(wrapper.find('.blocker').text()).toBe('Look up the issue you want fixed first.')
      expect(wrapper.find('.log-in').exists()).toBe(false)
    })

    it('looks up a pasted issue link without being asked', async () => {
      const { wrapper } = await openFund()

      await enterIssue(wrapper)

      expect(describeWorkItem).toHaveBeenCalledWith(ISSUE)
      expect(wrapper.find('.preview').text()).toContain('Retry a refused claim')
      expect(wrapper.find('.preview').text()).toContain('trevorism/attest#42 · open')
    })

    it('waits for a whole issue link, or for the funder to ask', async () => {
      const { wrapper } = await openFund()

      await enterIssue(wrapper, 'trevorism/attest#42')
      expect(describeWorkItem).not.toHaveBeenCalled()

      await wrapper.find('.look-up').trigger('click')
      await flushPromises()
      expect(describeWorkItem).toHaveBeenCalledWith('trevorism/attest#42')
    })

    it('looks up on Enter', async () => {
      const { wrapper } = await openFund()
      await enterIssue(wrapper, 'trevorism/attest#42')

      await wrapper.find('.issue-url input').trigger('keyup', { key: 'Enter' })
      await flushPromises()

      expect(describeWorkItem).toHaveBeenCalledWith('trevorism/attest#42')
    })

    it('keeps the answer for the newest issue when lookups finish out of order', async () => {
      const first = deferred()
      const second = deferred()
      describeWorkItem.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
      const { wrapper } = await openFund()

      await enterIssue(wrapper, ISSUE)
      await enterIssue(wrapper, 'https://github.com/trevorism/docket/issues/5')
      second.resolve(workItem({ ref: 'github:trevorism/docket#5', title: 'Parse opt-out files' }))
      await flushPromises()
      first.resolve(ITEM)
      await flushPromises()

      expect(wrapper.find('.preview').text()).toContain('Parse opt-out files')
      expect(wrapper.find('.look-up').attributes('data-loading')).toBeUndefined()
    })

    it('says why an issue could not be read', async () => {
      describeWorkItem.mockRejectedValue({ response: { data: { message: 'No such issue' } } })
      const { wrapper } = await openFund()

      await enterIssue(wrapper)

      expect(wrapper.find('.problem').text()).toBe('No such issue')
      expect(wrapper.find('.preview').exists()).toBe(false)
    })

    it('refuses an issue whose maintainers turned bounties away', async () => {
      describeWorkItem.mockResolvedValue(
        workItem({ fundable: false, optedOut: true, optedOutBecause: 'the repository opts out' })
      )
      const { wrapper } = await openFund()

      await enterIssue(wrapper)

      expect(wrapper.find('.unfundable').text()).toBe('The maintainers refuse bounties here: the repository opts out.')
      expect(wrapper.find('.blocker').text()).toBe('Choose an open issue whose project takes bounties.')
    })

    it('refuses an issue that is already closed', async () => {
      describeWorkItem.mockResolvedValue(workItem({ fundable: false, state: 'closed' }))
      const { wrapper } = await openFund()

      await enterIssue(wrapper)

      expect(wrapper.find('.unfundable').text()).toBe('It is already closed, so a bounty locked now could never pay.')
    })
  })

  describe('a shared link', () => {
    it('fills the form from its query and looks the issue up', async () => {
      const { wrapper } = await openFund(`/fund?issue=${encodeURIComponent(ISSUE)}&ada=100&within=week`)

      expect(wrapper.find('.issue-url input').element.value).toBe(ISSUE)
      expect(describeWorkItem).toHaveBeenCalledTimes(1)
      expect(wrapper.find('.preview').exists()).toBe(true)
      expect(wrapper.find('.ada input').element.value).toBe('100')
      expect(chosen(wrapper, 'reward')).toEqual(['100 ADA'])
      expect(chosen(wrapper, 'deadline')).toEqual(['1 week'])
    })

    it('ignores what it cannot use', async () => {
      const { wrapper } = await openFund('/fund?ada=-5&within=forever')

      expect(wrapper.find('.ada input').element.value).toBe('50')
      expect(chosen(wrapper, 'deadline')).toEqual(['1 month'])
      expect(describeWorkItem).not.toHaveBeenCalled()
    })
  })

  describe('the cost', () => {
    it('adds the settlement fee to the reward', async () => {
      const { wrapper } = await openFund()

      expect(wrapper.find('.fee dd').text()).toBe('2.25 ADA')
      expect(wrapper.find('.total dd').text()).toBe('52.25 ADA + network fee')
    })

    it('recomputes the fee as the reward changes', async () => {
      const { wrapper } = await openFund()

      await choose(wrapper, 'reward', '100 ADA')

      expect(wrapper.find('.fee dd').text()).toBe('3.5 ADA')
      expect(wrapper.find('.total dd').text()).toBe('103.5 ADA + network fee')
    })

    it('caps the reward while the platform is new', async () => {
      market.state.terms = { ...TERMS, maxBountyLovelace: 100_000_000 }
      const { wrapper } = await openFund()
      await enterIssue(wrapper)

      await wrapper.find('.ada input').setValue('150')

      expect(wrapper.find('.over-cap').text()).toContain('can hold at most 100 ADA')
      expect(wrapper.find('.blocker').text()).toBe('Lower the reward to at most 100 ADA.')
    })

    it('warns that a reward under the floor is never paid out, and charges no fee for it', async () => {
      const { wrapper } = await openFund()

      await wrapper.find('.ada input').setValue('5')

      expect(wrapper.find('.under-floor').text()).toContain('at least 10 ADA')
      expect(wrapper.find('.fee').exists()).toBe(false)
      expect(wrapper.find('.total dd').text()).toBe('5 ADA + network fee')
    })

    it('says when the fee could not be read', async () => {
      market.state.terms = null
      market.state.termsError = 'attest is down'
      const { wrapper } = await openFund()

      expect(wrapper.find('.terms').text()).toContain('attest is down')
      expect(wrapper.find('.fee').exists()).toBe(false)
    })
  })

  describe('the deadline', () => {
    it('defaults to a month and says when the reward can come back', async () => {
      const { wrapper } = await openFund()

      expect(chosen(wrapper, 'deadline')).toEqual(['1 month'])
      expect(wrapper.find('.until').text()).toContain(dateOf(NOW + 30 * DAY))
    })

    it('asks for a date in the future', async () => {
      const { wrapper } = await openFund()
      await enterIssue(wrapper)

      await choose(wrapper, 'deadline', 'Pick a date')
      expect(wrapper.find('.until').exists()).toBe(false)
      expect(wrapper.find('.blocker').text()).toBe('Pick a deadline in the future.')

      await wrapper.find('.custom-deadline input').setValue('2026-12-01T12:00')
      expect(wrapper.find('.blocker').text()).toBe('Pick a deadline in the future.')
    })
  })

  describe('locking', () => {
    it('asks the funder to log in, keeping what they entered', async () => {
      const { wrapper, router } = await openFund()
      await enterIssue(wrapper)
      await choose(wrapper, 'deadline', '2 weeks')

      await wrapper.find('.log-in').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.query).toEqual({ issue: ISSUE, ada: '50', within: 'fortnight' })
      expect(__auth.login).toHaveBeenCalled()
    })

    it('asks for the wallet to fund it from once logged in', async () => {
      __auth.isAuthenticated.value = true
      const { wrapper } = await openFund()
      await enterIssue(wrapper)

      expect(wrapper.find('.picker').text()).toBe('Connect the wallet to fund it from, set to preprod.')
      expect(wrapper.find('.go').exists()).toBe(false)
    })

    it('keeps the wallet it will charge in view, beside the lock button', async () => {
      const { wrapper } = await readyToLock()

      expect(wrapper.find('.picker').exists()).toBe(true)
      expect(wrapper.find('.go').exists()).toBe(true)
    })

    it('shares a link that opens the bounty page on the live board', async () => {
      const { wrapper } = await readyToLock(createWebHashHistory())

      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(wrapper.find('.share-link').text()).toBe(`${window.location.origin}/#/bounty/lock-tx`)
    })

    it('locks the reward and hands back a link to share', async () => {
      const { wrapper } = await readyToLock()

      expect(wrapper.find('.go').text()).toBe('Lock 50 ADA')
      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(adapter.coins).toHaveBeenCalledWith(54_250_000)
      expect(prepareLock).toHaveBeenCalledWith({
        network: 'preprod',
        funderAddress: PAYEE,
        fundingUtxos: WALLET_COINS,
        ada: 50,
        deadline: NOW + 30 * DAY,
        workItem: 'github:trevorism/attest#42'
      })
      expect(signAndSubmit).toHaveBeenCalledWith(adapter, 'preprod', '84a4')
      expect(wrapper.find('.locked').text()).toContain('Retry a refused claim now carries 50 ADA')
      expect(wrapper.find('.share-link').text()).toBe(`${window.location.origin}/bounty/lock-tx`)
      expect(market.pendingLock('lock-tx')).toMatchObject({
        lovelace: 50_000_000,
        feedName: ITEM.feedName,
        subjectHex: ITEM.subjectHex,
        required: 'resolved',
        deadline: NOW + 30 * DAY,
        workItem: ITEM
      })
    })

    it('says so when the wallet cannot cover the reward, the fee and the network fee', async () => {
      const { wrapper } = await readyToLock()
      adapter.coins.mockResolvedValue([])

      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(prepareLock).not.toHaveBeenCalled()
      expect(wrapper.find('.problem').text()).toBe(
        'This wallet cannot cover the lock: it needs about 54.25 ADA, counting the fee and the network fee. Add ADA to it, then try again.'
      )
    })

    it('copies the link to share', async () => {
      const { wrapper } = await readyToLock()
      await wrapper.find('.go').trigger('click')
      await flushPromises()

      await wrapper.find('.copy-link').trigger('click')
      await flushPromises()

      expect(writeText).toHaveBeenCalledWith(`${window.location.origin}/bounty/lock-tx`)
      expect(wrapper.find('.copy-link').text()).toBe('Copied')
    })

    it('offers a badge for the issue that links back to the bounty', async () => {
      const { wrapper } = await readyToLock()
      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(wrapper.find('.badge .markdown').text()).toBe(
        `[![Cardano bounty](${window.location.origin}/api/work/item/${ITEM.id}/badge.svg?network=preprod)](${window.location.origin}/bounty/lock-tx)`
      )
    })

    it('learns the item id once locking has put the issue on the docket', async () => {
      describeWorkItem.mockResolvedValueOnce(workItem({ id: null, feedName: null }))
      const { wrapper } = await readyToLock()
      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(describeWorkItem).toHaveBeenCalledTimes(2)
      expect(wrapper.find('.badge .markdown').text()).toContain(`/api/work/item/${ITEM.id}/badge.svg`)
    })

    it('leaves the badge out when docket cannot name the item', async () => {
      describeWorkItem.mockResolvedValueOnce(workItem({ id: null, feedName: null }))
      describeWorkItem.mockRejectedValueOnce(new Error('docket is down'))
      const { wrapper } = await readyToLock()
      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(wrapper.find('.locked').exists()).toBe(true)
      expect(wrapper.find('.badge').exists()).toBe(false)
    })

    it('locks until the date the funder picked', async () => {
      const { wrapper } = await readyToLock()
      await choose(wrapper, 'deadline', 'Pick a date')
      await wrapper.find('.custom-deadline input').setValue('2027-02-01T12:00')

      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(prepareLock).toHaveBeenCalledWith(expect.objectContaining({ deadline: Date.parse('2027-02-01T12:00') }))
    })

    it('shows why the network refused the lock', async () => {
      const { wrapper } = await readyToLock()
      signAndSubmit.mockResolvedValue({ accepted: false, message: 'BadInputsUTxO' })

      await wrapper.find('.go').trigger('click')
      await flushPromises()

      expect(wrapper.find('.problem').text()).toBe('BadInputsUTxO')
      expect(wrapper.find('.locked').exists()).toBe(false)
      expect(market.state.pending).toEqual([])
    })
  })
})
