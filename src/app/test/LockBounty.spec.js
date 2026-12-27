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

    await wrapper.find('button').trigger('click')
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

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareLock).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Pick a deadline')
  })

  it('shows the reason the service refused', async () => {
    prepareLock.mockRejectedValue({ response: { data: { message: 'A bounty deadline must be in the future' } } })
    const wrapper = mountForm()
    wrapper.vm.deadlineLocal = '2020-01-01T00:00'

    await wrapper.find('button').trigger('click')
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

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareLock.mock.calls[0][0].feedPolicyId).toBe(ATTEST_FEED.feedPolicyId)
  })

  it('says how fresh a feed is, because a stale one pays nobody', () => {
    const wrapper = mountForm()

    expect(wrapper.vm.feedLabel(ATTEST_FEED)).toContain('testsuite:attest:cucumber')
    expect(wrapper.vm.feedLabel(ATTEST_FEED)).toContain('last attested')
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

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('tx7')
  })

  it('treats a node refusal as a failure rather than a success', async () => {
    prepareLock.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: false, message: 'ValueNotConservedUTxO' })
    const wrapper = mountForm()
    wrapper.vm.deadlineLocal = '2027-01-01T00:00'

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('ValueNotConservedUTxO')
    expect(wrapper.text()).not.toContain('Locked.')
  })
})
