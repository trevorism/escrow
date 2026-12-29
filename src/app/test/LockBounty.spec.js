import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import LockBounty from '../src/components/LockBounty.vue'
import { prepareLock, fetchFeeds, signAndSubmit, describeWorkItem } from '../src/bounties'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, prepareLock: vi.fn(), fetchFeeds: vi.fn(), signAndSubmit: vi.fn(), describeWorkItem: vi.fn() }
})

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-input': { template: '<input />', props: ['modelValue'] },
  'va-select': { template: '<select />', props: ['modelValue', 'options'] },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
}

const ATTEST_FEED = {
  feedName: 'testsuite:attest:cucumber',
  feedPolicyId: '1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f',
  subjectHex: '36353931363433313231363134383438',
  observedAt: 1798401555000,
  sequence: 1
}

function mountForm(kind = 'suite') {
  const wrapper = mount(LockBounty, {
    props: { adapter: { sign: vi.fn() }, address: 'addr_test1x', network: 'preprod' },
    global: { stubs }
  })
  wrapper.vm.kind = kind
  return wrapper
}

beforeEach(() => {
  describeWorkItem.mockReset()
  prepareLock.mockReset()
  signAndSubmit.mockReset()
  fetchFeeds.mockReset()
  fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [] })
})

describe('LockBounty', () => {
  it('turns the form into a lock request and shows the transaction', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx1' })
    const wrapper = mountForm()
    wrapper.vm.feedName = 'testsuite:acceptance'
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    const request = prepareLock.mock.calls[0][0]
    expect(request.funderAddress).toBe('addr_test1x')
    expect(request.feedName).toBe('testsuite:acceptance')
    expect(request.deadline).toBe(Date.parse('2027-01-01T00:00'))
    expect(wrapper.text()).toContain('tx1')
  })

  it('tells the board what it locked, so the board can show it before the chain does', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx1' })
    const wrapper = mountForm()
    wrapper.vm.feedName = 'testsuite:acceptance'
    wrapper.vm.subjectHex = 'abcd'
    wrapper.vm.ada = 12.5
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('locked')[0][0]).toEqual({
      transactionId: 'tx1',
      lovelace: 12500000,
      feedName: 'testsuite:acceptance',
      subjectHex: 'abcd',
      required: 'pass',
      deadline: Date.parse('2027-01-01T00:00')
    })
  })

  it('tells the board nothing when the network refused the lock', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: false, message: 'BadInputsUTxO' })
    const wrapper = mountForm()
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('locked')).toBeUndefined()
  })

  it('will not build anything without a deadline', async () => {
    const wrapper = mountForm()

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Pick a deadline')
  })

  it('shows the reason the service refused', async () => {
    prepareLock.mockRejectedValue({ response: { data: { message: 'A bounty deadline must be in the future' } } })
    const wrapper = mountForm()
    wrapper.vm.deadlineLocal = '2020-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('must be in the future')
  })

  it('picking a feed fills in the three fields a funder would otherwise transcribe', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [ATTEST_FEED] })
    const wrapper = mountForm()
    await flushPromises()

    wrapper.vm.chosenFeed = ATTEST_FEED
    await flushPromises()

    expect(wrapper.vm.feedPolicyId).toBe(ATTEST_FEED.feedPolicyId)
    expect(wrapper.vm.feedName).toBe('testsuite:attest:cucumber')
    expect(wrapper.vm.subjectHex).toBe(ATTEST_FEED.subjectHex)
  })

  it('a picked feed still ends up in the lock request', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [ATTEST_FEED] })
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx9' })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = ATTEST_FEED
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'
    await flushPromises()

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock.mock.calls[0][0].feedPolicyId).toBe(ATTEST_FEED.feedPolicyId)
  })

  it('a picked feed folds the three hex fields away rather than leaving them to be edited', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [ATTEST_FEED] })
    const wrapper = mountForm()
    await flushPromises()
    const beforePicking = wrapper.findAll('input').length

    wrapper.vm.chosenFeed = ATTEST_FEED
    await flushPromises()

    expect(wrapper.findAll('input').length).toBe(beforePicking - 3)
    expect(wrapper.text()).toContain('Subject')
    expect(wrapper.text()).toContain('policy')
  })

  it('the folded fields come back when a funder asks to change them', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [ATTEST_FEED] })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = ATTEST_FEED
    await flushPromises()

    await wrapper.find('button.change').trigger('click')

    expect(wrapper.vm.feedFieldsVisible).toBe(true)
    expect(wrapper.vm.feedPolicyId).toBe(ATTEST_FEED.feedPolicyId)
  })

  it('an oracle that cannot be asked leaves every field on screen to be typed into', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', problem: 'Could not reach the oracle', feeds: [] })
    const wrapper = mountForm()
    await flushPromises()

    expect(wrapper.vm.feedFieldsVisible).toBe(true)
  })

  it('says how long ago the suite last ran, so a funder can tell whether it runs at all', () => {
    const observedAt = 1798400000000

    const label = mountForm().vm.feedLabel({ ...ATTEST_FEED, observedAt }, observedAt + 4 * 3600000)

    expect(label).toContain('testsuite:attest:cucumber')
    expect(label).toContain('suite last ran 4h ago')
  })

  it('reports a recent run in minutes rather than as zero hours', () => {
    const observedAt = 1798400000000

    expect(mountForm().vm.feedLabel({ ...ATTEST_FEED, observedAt }, observedAt + 56 * 60000)).toContain('56 minutes')
  })

  it('says so plainly when a feed has never been attested', () => {
    expect(mountForm().vm.feedLabel({ ...ATTEST_FEED, observedAt: 0 })).toContain('never attested')
  })

  it('asks for no claim window, because any run after locking settles the bounty until the deadline', async () => {
    const wrapper = mountForm()
    await wrapper.vm.$nextTick()

    expect(wrapper.vm.stalenessMinutes).toBeUndefined()
    expect(wrapper.text()).toContain('Only a run of the suite after you lock can settle this bounty')
    expect(wrapper.text()).toContain('stays claimable until the deadline')
  })

  it('sends no staleness bound in the lock request', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx2' })
    const wrapper = mountForm()
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock.mock.calls[0][0]).not.toHaveProperty('maxStaleness')
  })

  it('an oracle that cannot be asked leaves the fields usable by hand', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', problem: 'Could not reach the oracle', feeds: [] })
    const wrapper = mountForm()
    await flushPromises()

    expect(wrapper.text()).toContain('enter one by hand')
    expect(wrapper.text()).toContain('Could not reach the oracle')
  })

  it('a directory that throws does not stop a bounty being locked', async () => {
    fetchFeeds.mockRejectedValue(new Error('network down'))
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx7' })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.feedPolicyId = 'aa'.repeat(28)
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('tx7')
  })

  it('warns when the reward is under what the oracle will attest for', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [], minBountyLovelace: 5000000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 2
    await flushPromises()

    expect(wrapper.text()).toContain('at least 5 ADA')
    expect(wrapper.text()).toContain('nothing will publish against it')
  })

  it('leaves a reward at the floor alone', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [], minBountyLovelace: 5000000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 5
    await flushPromises()

    expect(wrapper.text()).not.toContain('at least 5 ADA')
  })

  const SETTLEMENT_FEE = {
    address: 'addr_test1platform',
    feedPolicyId: ATTEST_FEED.feedPolicyId,
    costLovelace: 600000,
    marginBasisPoints: 100,
    minimumLovelace: 1000000
  }

  it('tells the funder the settlement fee before they sign, and that it is kept either way', async () => {
    fetchFeeds.mockResolvedValue({
      network: 'preprod', feeds: [ATTEST_FEED], minBountyLovelace: 5000000, settlementFee: SETTLEMENT_FEE
    })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = ATTEST_FEED
    wrapper.vm.ada = 50
    await flushPromises()

    expect(wrapper.text()).toContain('settlement fee of 1.1 ADA')
    expect(wrapper.text()).toContain('kept whether or not the bounty is claimed')
  })

  it('shows no fee for a feed the platform does not service', async () => {
    fetchFeeds.mockResolvedValue({
      network: 'preprod', feeds: [ATTEST_FEED], minBountyLovelace: 5000000, settlementFee: SETTLEMENT_FEE
    })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.feedPolicyId = 'aa'.repeat(28)
    await flushPromises()

    expect(wrapper.text()).not.toContain('settlement fee')
  })

  it('shows no fee where the platform charges none', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [ATTEST_FEED], minBountyLovelace: 5000000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = ATTEST_FEED
    await flushPromises()

    expect(wrapper.text()).not.toContain('settlement fee')
  })

  it('an oracle that names no floor warns about nothing', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [] })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 0.1
    await flushPromises()

    expect(wrapper.text()).not.toContain('only attests')
  })

  it('a bounty the oracle will not serve can still be locked, because the warning is advice', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [], minBountyLovelace: 5000000 })
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx3' })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 2
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('tx3')
  })

  it('treats a node refusal as a failure rather than a success', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: false, message: 'ValueNotConservedUTxO' })
    const wrapper = mountForm()
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('ValueNotConservedUTxO')
    expect(wrapper.text()).not.toContain('Locked.')
  })
})

describe('LockBounty on a work item', () => {
  const ISSUE_URL = 'https://github.com/trevorism/attest/issues/42'

  const OPEN_ITEM = {
    id: '917267905328938830',
    ref: 'github:trevorism/attest#42',
    tracker: 'github',
    title: 'Retry a refused claim',
    url: ISSUE_URL,
    state: 'open',
    optedOut: false,
    fundable: true,
    feedName: 'work:917267905328938830',
    subjectHex: '393137323637393035333238393338383330'
  }

  const WORK_FEE = {
    feedPolicyId: '1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f',
    costLovelace: 1000000,
    marginBasisPoints: 100,
    minimumLovelace: 1000000
  }

  async function lookedUp(item = OPEN_ITEM) {
    describeWorkItem.mockResolvedValue(item)
    const wrapper = mountForm('work')
    await flushPromises()
    wrapper.vm.itemRef = ` ${ISSUE_URL} `
    await flushPromises()
    await wrapper.find('button.look-up').trigger('click')
    await flushPromises()
    return wrapper
  }

  it('opens on a work item, since paying for solved problems is what bounties are for', async () => {
    const wrapper = mount(LockBounty, {
      props: { adapter: { sign: vi.fn() }, address: 'addr_test1x', network: 'preprod' },
      global: { stubs }
    })
    await flushPromises()

    expect(wrapper.vm.kind).toBe('work')
    expect(wrapper.text()).not.toContain('Only a run of the suite')
  })

  it('tells the funder the maintainers decide, and never agreed to anything', async () => {
    const wrapper = mountForm('work')
    await flushPromises()

    expect(wrapper.text()).toContain("Paid to whoever's accepted contribution resolves this")
    expect(wrapper.text()).toContain('including their own work')
    expect(wrapper.text()).toContain('have not necessarily agreed to this bounty')
  })

  it('looks the issue up and shows what it is before anything is locked', async () => {
    const wrapper = await lookedUp()

    expect(describeWorkItem).toHaveBeenCalledWith(ISSUE_URL)
    expect(wrapper.text()).toContain('Retry a refused claim')
    expect(wrapper.text()).toContain('github:trevorism/attest#42')
    expect(wrapper.find('.unfundable').exists()).toBe(false)
  })

  it('says a closed issue could never pay', async () => {
    const wrapper = await lookedUp({ ...OPEN_ITEM, state: 'closed', fundable: false })

    expect(wrapper.find('.unfundable').text()).toContain('already closed')
  })

  it('passes on why the maintainers refuse bounties', async () => {
    const wrapper = await lookedUp({ ...OPEN_ITEM, optedOut: true, optedOutBecause: 'we fund our own work', fundable: false })

    expect(wrapper.find('.unfundable').text()).toContain('refuse bounties here: we fund our own work')
  })

  it('shows why docket could not find the issue', async () => {
    describeWorkItem.mockRejectedValue({ response: { data: { message: "'nope' is not a work item reference" } } })
    const wrapper = mountForm('work')
    await flushPromises()
    wrapper.vm.itemRef = 'nope'

    await wrapper.find('button.look-up').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain("'nope' is not a work item reference")
  })

  it('locks on the item alone, leaving its feed, subject and result to the service', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx9' })
    const wrapper = await lookedUp()
    wrapper.vm.ada = 25
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock).toHaveBeenCalledWith({
      network: 'preprod',
      funderAddress: 'addr_test1x',
      ada: 25,
      deadline: Date.parse('2027-01-01T00:00'),
      workItem: 'github:trevorism/attest#42'
    })
    expect(wrapper.text()).toContain('tx9')
  })

  it('will not lock before the issue has been looked up', async () => {
    const wrapper = mountForm('work')
    await flushPromises()
    wrapper.vm.itemRef = ISSUE_URL
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Look up an open work item')
  })

  it('will not lock an issue that cannot be funded', async () => {
    const wrapper = await lookedUp({ ...OPEN_ITEM, state: 'closed', fundable: false })
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock).not.toHaveBeenCalled()
  })

  it('forgets the looked-up item once the issue is edited, so it cannot lock on the wrong one', async () => {
    const wrapper = await lookedUp()

    wrapper.vm.itemRef = 'https://github.com/trevorism/attest/issues/43'
    await flushPromises()

    expect(wrapper.text()).not.toContain('Retry a refused claim')
    expect(wrapper.vm.item).toBe(null)
  })

  it('tells the board which item it locked on, so the pending row can name it', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx9' })
    const wrapper = await lookedUp()
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    const locked = wrapper.emitted('locked')[0][0]
    expect(locked.workItem).toEqual(OPEN_ITEM)
    expect(locked.required).toBe('resolved')
    expect(locked.transactionId).toBe('tx9')
  })

  it('charges the settlement fee on a work item, whose feed only the oracle publishes', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [], minBountyLovelace: 5000000, settlementFee: WORK_FEE })
    const wrapper = mountForm('work')
    await flushPromises()
    wrapper.vm.ada = 50
    await flushPromises()

    expect(wrapper.text()).toContain('settlement fee of 1.5 ADA')
  })
})
