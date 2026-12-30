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

const ISSUE_URL = 'https://github.com/trevorism/attest/issues/42'

const ORACLE_POLICY = '1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f'

const OPEN_ITEM = {
  ref: 'github:trevorism/attest#42',
  tracker: 'github:trevorism/attest',
  title: 'Retry a refused claim',
  url: ISSUE_URL,
  state: 'open',
  optedOut: false,
  fundable: true
}

const SETTLEMENT_FEE = {
  address: 'addr_test1platform',
  feedPolicyId: ORACLE_POLICY,
  costLovelace: 1000000,
  marginBasisPoints: 100,
  minimumLovelace: 1000000
}

const DEADLINE = '2027-01-01T00:00'

function mountForm() {
  return mount(LockBounty, {
    props: { adapter: { sign: vi.fn() }, address: 'addr_test1x', network: 'preprod' },
    global: { stubs }
  })
}

async function lookedUp(item = OPEN_ITEM) {
  describeWorkItem.mockResolvedValue(item)
  const wrapper = mountForm()
  await flushPromises()
  wrapper.vm.itemRef = ` ${ISSUE_URL} `
  await flushPromises()
  await wrapper.find('button.look-up').trigger('click')
  await flushPromises()
  return wrapper
}

async function locking(item = OPEN_ITEM) {
  const wrapper = await lookedUp(item)
  wrapper.vm.deadlineLocal = DEADLINE
  await wrapper.find('button.go').trigger('click')
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  describeWorkItem.mockReset()
  prepareLock.mockReset()
  signAndSubmit.mockReset()
  fetchFeeds.mockReset()
  fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY, feeds: [] })
  prepareLock.mockResolvedValue({ cborHex: '84a3' })
  signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx9' })
})

describe('LockBounty', () => {
  it('funds work items only: a test suite can no longer be named', async () => {
    const wrapper = mountForm()
    await flushPromises()

    expect(wrapper.text()).toContain('Fund a work item')
    expect(wrapper.text()).not.toContain('test suite')
    expect(wrapper.find('select').exists()).toBe(false)
    expect(wrapper.findAll('input').length).toBe(3)
  })

  it('tells the funder the maintainers decide, and never agreed to anything', async () => {
    const wrapper = mountForm()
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
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.itemRef = 'nope'

    await wrapper.find('button.look-up').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain("'nope' is not a work item reference")
  })

  it('locks on the item alone, leaving its feed, subject and result to the service', async () => {
    const wrapper = await lookedUp()
    wrapper.vm.ada = 25
    wrapper.vm.deadlineLocal = DEADLINE

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock).toHaveBeenCalledWith({
      network: 'preprod',
      funderAddress: 'addr_test1x',
      ada: 25,
      deadline: Date.parse(DEADLINE),
      workItem: 'github:trevorism/attest#42'
    })
    expect(wrapper.text()).toContain('tx9')
  })

  it('will not lock before the issue has been looked up', async () => {
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.itemRef = ISSUE_URL
    wrapper.vm.deadlineLocal = DEADLINE

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Look up an open work item')
  })

  it('will not lock an issue that cannot be funded', async () => {
    await locking({ ...OPEN_ITEM, state: 'closed', fundable: false })

    expect(prepareLock).not.toHaveBeenCalled()
  })

  it('will not build anything without a deadline', async () => {
    const wrapper = await lookedUp()

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(prepareLock).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Pick a deadline')
  })

  it('forgets the looked-up item once the issue is edited, so it cannot lock on the wrong one', async () => {
    const wrapper = await lookedUp()

    wrapper.vm.itemRef = 'https://github.com/trevorism/attest/issues/43'
    await flushPromises()

    expect(wrapper.text()).not.toContain('Retry a refused claim')
    expect(wrapper.vm.item).toBe(null)
  })

  it('tells the board which item it locked on, so the pending row can name it', async () => {
    const wrapper = await lookedUp()
    wrapper.vm.ada = 12.5
    wrapper.vm.deadlineLocal = DEADLINE

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('locked')[0][0]).toEqual({
      transactionId: 'tx9',
      lovelace: 12500000,
      feedName: OPEN_ITEM.ref,
      subjectHex: '',
      required: 'resolved',
      deadline: Date.parse(DEADLINE),
      workItem: OPEN_ITEM
    })
  })

  it('shows the reason the service refused', async () => {
    prepareLock.mockRejectedValue({ response: { data: { message: 'github:trevorism/attest#42 cannot be funded: it is closed' } } })

    const wrapper = await locking()

    expect(wrapper.text()).toContain('cannot be funded: it is closed')
  })

  it('treats a node refusal as a failure rather than a success', async () => {
    signAndSubmit.mockResolvedValue({ accepted: false, message: 'ValueNotConservedUTxO' })

    const wrapper = await locking()

    expect(wrapper.text()).toContain('ValueNotConservedUTxO')
    expect(wrapper.text()).not.toContain('Locked.')
    expect(wrapper.emitted('locked')).toBeUndefined()
  })

  it('tells the funder the settlement fee before they sign, and that it is kept either way', async () => {
    fetchFeeds.mockResolvedValue({
      network: 'preprod', feedPolicyId: ORACLE_POLICY, minBountyLovelace: 5000000, settlementFee: SETTLEMENT_FEE
    })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 50
    await flushPromises()

    expect(wrapper.text()).toContain('settlement fee of 1.5 ADA')
    expect(wrapper.text()).toContain('kept whether or not the bounty is claimed')
  })

  it('shows no fee when the oracle mints under a policy the platform does not charge for', async () => {
    fetchFeeds.mockResolvedValue({
      network: 'preprod', feedPolicyId: 'aa'.repeat(28), minBountyLovelace: 5000000, settlementFee: SETTLEMENT_FEE
    })
    const wrapper = mountForm()
    await flushPromises()

    expect(wrapper.text()).not.toContain('settlement fee')
  })

  it('shows no fee where the platform charges none', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY, minBountyLovelace: 5000000 })
    const wrapper = mountForm()
    await flushPromises()

    expect(wrapper.text()).not.toContain('settlement fee')
  })

  it('warns when the reward is under what the oracle will attest for', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY, minBountyLovelace: 5000000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 2
    await flushPromises()

    expect(wrapper.text()).toContain('at least 5 ADA')
    expect(wrapper.text()).toContain('nothing will publish against it')
  })

  it('leaves a reward at the floor alone', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY, minBountyLovelace: 5000000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 5
    await flushPromises()

    expect(wrapper.text()).not.toContain('at least 5 ADA')
  })

  it('an oracle that names no floor warns about nothing', async () => {
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 0.1
    await flushPromises()

    expect(wrapper.text()).not.toContain('only attests')
  })

  it('a bounty the oracle will not serve can still be locked, because the warning is advice', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY, minBountyLovelace: 5000000 })
    const wrapper = await lookedUp()
    wrapper.vm.ada = 2
    wrapper.vm.deadlineLocal = DEADLINE

    await wrapper.find('button.go').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('tx9')
  })

  it('says when the oracle could not be asked for its terms', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', problem: 'Could not reach the oracle', feeds: [] })
    const wrapper = mountForm()
    await flushPromises()

    expect(wrapper.find('.terms').text()).toContain('Could not reach the oracle')
  })

  it('a directory that throws does not stop a bounty being locked, since the service reads its own', async () => {
    fetchFeeds.mockRejectedValue(new Error('network down'))

    const wrapper = await locking()

    expect(wrapper.find('.terms').text()).toContain('network down')
    expect(wrapper.text()).toContain('tx9')
  })

  it('warns before signing when the reward is over the cap this network has while the platform is new', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY, maxBountyLovelace: 100000000 })
    const wrapper = mountForm()
    await flushPromises()
    wrapper.vm.ada = 150
    await flushPromises()

    expect(wrapper.find('.over-cap').text()).toContain('at most 100 ADA')
  })

  it('says nothing about a cap at or under it, or where there is none', async () => {
    fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY, maxBountyLovelace: 100000000 })
    const capped = mountForm()
    await flushPromises()
    capped.vm.ada = 100
    await flushPromises()

    fetchFeeds.mockResolvedValue({ network: 'preprod', feedPolicyId: ORACLE_POLICY })
    const uncapped = mountForm()
    await flushPromises()
    uncapped.vm.ada = 5000
    await flushPromises()

    expect(capped.find('.over-cap').exists()).toBe(false)
    expect(uncapped.find('.over-cap').exists()).toBe(false)
  })
})
