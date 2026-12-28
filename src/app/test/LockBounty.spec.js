import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import LockBounty from '../src/components/LockBounty.vue'
import { prepareLock, fetchFeeds, signAndSubmit } from '../src/bounties'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, prepareLock: vi.fn(), fetchFeeds: vi.fn(), signAndSubmit: vi.fn() }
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

function mountForm() {
  return mount(LockBounty, {
    props: { adapter: { sign: vi.fn() }, address: 'addr_test1x', network: 'preprod' },
    global: { stubs }
  })
}

beforeEach(() => {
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
    wrapper.vm.stalenessMinutes = 30

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    const request = prepareLock.mock.calls[0][0]
    expect(request.funderAddress).toBe('addr_test1x')
    expect(request.feedName).toBe('testsuite:acceptance')
    expect(request.maxStaleness).toBe(1800000)
    expect(request.deadline).toBe(Date.parse('2027-01-01T00:00'))
    expect(wrapper.text()).toContain('tx1')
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

  it('says how old the test run is, not when it was published, because that is what expires', () => {
    const wrapper = mountForm()
    const observedAt = 1798400000000
    wrapper.vm.now = observedAt + 4 * 3600000

    const label = wrapper.vm.feedLabel({ ...ATTEST_FEED, observedAt })

    expect(label).toContain('testsuite:attest:cucumber')
    expect(label).toContain('test ran 4h ago')
  })

  it('says so plainly when a feed has never been attested', () => {
    expect(mountForm().vm.feedLabel({ ...ATTEST_FEED, observedAt: 0 })).toContain('never attested')
  })

  it('defaults to a claim window that does not trip its own warnings', async () => {
    fetchFeeds.mockResolvedValue({
      network: 'preprod',
      feeds: [ATTEST_FEED],
      minBountyLovelace: 5000000,
      minPublishIntervalMillis: 3600000
    })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = { ...ATTEST_FEED, observedAt: wrapper.vm.now - 4 * 3600000 }
    await flushPromises()

    expect(wrapper.text()).not.toContain('nothing currently on chain')
    expect(wrapper.text()).not.toContain('republishes at most once')
    expect(wrapper.text()).not.toContain('only attests for bounties')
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

  it('warns when the claim window is shorter than the gap between publishes', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [], minPublishIntervalMillis: 3600000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.stalenessMinutes = 60
    await flushPromises()

    expect(wrapper.text()).toContain('once every 60 minutes')
  })

  it('leaves a claim window longer than the gap between publishes alone', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [], minPublishIntervalMillis: 3600000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.stalenessMinutes = 61
    await flushPromises()

    expect(wrapper.text()).not.toContain('once every 60 minutes')
  })

  it('warns that nothing on chain can settle a window shorter than the newest attestation', async () => {
    const observedAt = 1798400000000
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [{ ...ATTEST_FEED, observedAt }] })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = { ...ATTEST_FEED, observedAt }
    wrapper.vm.now = observedAt + 4 * 3600000
    wrapper.vm.stalenessMinutes = 60
    await flushPromises()

    expect(wrapper.text()).toContain('newest attestation for this feed is 4h old')
    expect(wrapper.text()).toContain('nothing currently on chain can settle this bounty')
    expect(wrapper.text()).toContain('when the suite')
  })

  it('leaves a window longer than the newest attestation alone', async () => {
    const observedAt = 1798400000000
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [{ ...ATTEST_FEED, observedAt }] })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = { ...ATTEST_FEED, observedAt }
    wrapper.vm.now = observedAt + 4 * 3600000
    wrapper.vm.stalenessMinutes = 300
    await flushPromises()

    expect(wrapper.text()).not.toContain('nothing currently on chain')
  })

  it('names the observation age rather than the publish interval when both would fire', async () => {
    const observedAt = 1798400000000
    fetchFeeds.mockResolvedValue({
      network: 'preprod',
      feeds: [{ ...ATTEST_FEED, observedAt }],
      minPublishIntervalMillis: 3600000
    })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = { ...ATTEST_FEED, observedAt }
    wrapper.vm.now = observedAt + 4 * 3600000
    wrapper.vm.stalenessMinutes = 60
    await flushPromises()

    expect(wrapper.text()).toContain('nothing currently on chain can settle this bounty')
    expect(wrapper.text()).not.toContain('republishes at most once')
  })

  it('falls back to the publish interval when the feed was typed in and its age is unknown', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [], minPublishIntervalMillis: 3600000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.feedName = 'testsuite:typed:by:hand'
    wrapper.vm.stalenessMinutes = 60
    await flushPromises()

    expect(wrapper.text()).toContain('republishes at most once every 60 minutes')
  })

  it('reports the age in minutes while it is still under an hour', async () => {
    const observedAt = 1798400000000
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [{ ...ATTEST_FEED, observedAt }] })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.chosenFeed = { ...ATTEST_FEED, observedAt }
    wrapper.vm.now = observedAt + 56 * 60000
    wrapper.vm.stalenessMinutes = 30
    await flushPromises()

    expect(wrapper.text()).toContain('56 minutes old')
  })

  it('an oracle that names no floors warns about nothing', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feeds: [] })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 0.1
    wrapper.vm.stalenessMinutes = 1
    await flushPromises()

    expect(wrapper.text()).not.toContain('only attests')
    expect(wrapper.text()).not.toContain('republishes at most')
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
