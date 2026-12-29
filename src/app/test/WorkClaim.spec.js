import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import WorkClaim from '../src/components/WorkClaim.vue'
import { checkWorkItem, fetchWorkResolution, utf8Hex } from '../src/bounties'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, checkWorkItem: vi.fn(), fetchWorkResolution: vi.fn() }
})

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-input': { template: '<input />', props: ['modelValue'] },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
}

const ITEM_ID = '917267905328938830'

const BOUNTY = {
  utxo: { txHash: 'aa', outputIndex: 0 },
  lovelace: '25000000',
  feedName: `work:${ITEM_ID}`,
  subjectHex: '393137323637393035333238393338383330',
  required: 'resolved',
  deadline: 1798419877000,
  expired: false,
  workItem: {
    id: ITEM_ID,
    ref: 'github:trevorism/attest#42',
    title: 'Retry a refused claim',
    url: 'https://github.com/trevorism/attest/issues/42'
  }
}

const UNRESOLVED = { itemId: ITEM_ID, resolved: false, unresolvedBecause: 'it is still open' }

const RESOLVED = {
  itemId: ITEM_ID,
  resolved: true,
  resolvedAt: 1798410000000,
  contribution: { ref: 'github:trevorism/attest/pull/57', url: 'https://github.com/trevorism/attest/pull/57' }
}

const SIGNED = { signature: '845846a201276761', key: 'a4010103272006' }

function mountClaim(adapter = { sign: vi.fn(), signData: vi.fn(() => Promise.resolve(SIGNED)) }) {
  return mount(WorkClaim, {
    props: { adapter, address: 'addr_test1me', network: 'preprod', bounty: BOUNTY },
    global: { stubs }
  })
}

beforeEach(() => {
  checkWorkItem.mockReset()
  fetchWorkResolution.mockReset()
  fetchWorkResolution.mockResolvedValue(UNRESOLVED)
})

describe('WorkClaim', () => {
  it('names the work item and what it pays, rather than an opaque feed', async () => {
    const wrapper = mountClaim()
    await flushPromises()

    expect(wrapper.text()).toContain('Retry a refused claim')
    expect(wrapper.text()).toContain('25 ADA')
    expect(wrapper.text()).not.toContain(`work:${ITEM_ID}`)
  })

  it('says why the item does not count as resolved yet', async () => {
    const wrapper = mountClaim()
    await flushPromises()

    expect(fetchWorkResolution).toHaveBeenCalledWith(ITEM_ID)
    expect(wrapper.text()).toContain('Not resolved yet: it is still open')
  })

  it('shows the contribution that resolved it, and starts the claim from it', async () => {
    fetchWorkResolution.mockResolvedValue(RESOLVED)
    const wrapper = mountClaim()
    await flushPromises()

    expect(wrapper.text()).toContain('Resolved by')
    expect(wrapper.text()).toContain('github:trevorism/attest/pull/57')
    expect(wrapper.vm.contribution).toBe('https://github.com/trevorism/attest/pull/57')
  })

  it('signs the claim message for this network and pull request, and writes the comment to post', async () => {
    const adapter = { sign: vi.fn(), signData: vi.fn(() => Promise.resolve(SIGNED)) }
    const wrapper = mountClaim(adapter)
    await flushPromises()
    wrapper.vm.contribution = 'https://github.com/Trevorism/attest/pull/57/files'

    await wrapper.find('button.sign').trigger('click')
    await flushPromises()

    expect(adapter.signData).toHaveBeenCalledWith(
      utf8Hex('trevorism-bounty-claim/v1 preprod github:trevorism/attest/pull/57')
    )
    expect(wrapper.find('pre.comment').text()).toBe(
      [
        'trevorism-bounty-claim/v1',
        'contribution: github:trevorism/attest/pull/57',
        'network: preprod',
        'address: addr_test1me',
        'signature: 845846a201276761',
        'key: a4010103272006'
      ].join('\n')
    )
    expect(wrapper.text()).toContain('from the GitHub account that opened it')
  })

  it('refuses to sign for something that is not a pull request', async () => {
    const adapter = { sign: vi.fn(), signData: vi.fn() }
    const wrapper = mountClaim(adapter)
    await flushPromises()
    wrapper.vm.contribution = 'https://github.com/trevorism/attest/issues/42'

    await wrapper.find('button.sign').trigger('click')
    await flushPromises()

    expect(adapter.signData).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('link to your pull request')
    expect(wrapper.find('pre.comment').exists()).toBe(false)
  })

  it('says so when the wallet cannot sign messages', async () => {
    const wrapper = mountClaim({ sign: vi.fn() })
    await flushPromises()
    wrapper.vm.contribution = 'https://github.com/trevorism/attest/pull/57'

    await wrapper.find('button.sign').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('cannot sign a payout claim')
  })

  it('shows the reason a wallet refused to sign', async () => {
    const wrapper = mountClaim({ sign: vi.fn(), signData: vi.fn(() => Promise.reject(new Error('user declined'))) })
    await flushPromises()
    wrapper.vm.contribution = 'https://github.com/trevorism/attest/pull/57'

    await wrapper.find('button.sign').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('user declined')
  })

  it('copies the comment so it lands on the pull request unedited', async () => {
    const writeText = vi.fn(() => Promise.resolve())
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    const wrapper = mountClaim()
    await flushPromises()
    wrapper.vm.contribution = 'https://github.com/trevorism/attest/pull/57'
    await wrapper.find('button.sign').trigger('click')
    await flushPromises()

    await wrapper.find('button.copy').trigger('click')
    await flushPromises()

    expect(writeText).toHaveBeenCalledWith(wrapper.find('pre.comment').text())
    expect(wrapper.find('button.copy').text()).toBe('Copied')
  })

  it('asks the oracle to check this one item, and links what it did', async () => {
    checkWorkItem.mockResolvedValue({
      published: [{ transactionId: 'feedtx', accepted: true }],
      claimed: [{ transactionId: 'paytx', accepted: true }],
      declined: [],
      unclaimed: []
    })
    const wrapper = mountClaim()
    await flushPromises()

    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    expect(checkWorkItem).toHaveBeenCalledWith('preprod', ITEM_ID)
    expect(wrapper.find('.published a').attributes('href')).toBe('https://preprod.cardanoscan.io/transaction/feedtx')
    expect(wrapper.find('.claimed a').attributes('href')).toBe('https://preprod.cardanoscan.io/transaction/paytx')
    expect(wrapper.emitted('checked')).toHaveLength(1)
  })

  it('shows only the reasons about this item when the oracle explains several', async () => {
    checkWorkItem.mockResolvedValue({
      published: [],
      claimed: [],
      declined: [
        `work:${ITEM_ID} / 3931 has no valid payout claim from the author of github:trevorism/attest/pull/57`,
        `work:${ITEM_ID}1 / 3931 is unrelated`,
        'testsuite:attest:cucumber / 3635 last ran too recently'
      ],
      unclaimed: []
    })
    const wrapper = mountClaim()
    await flushPromises()

    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    const reasons = wrapper.findAll('.reason').map((reason) => reason.text())
    expect(reasons).toEqual([
      `work:${ITEM_ID} / 3931 has no valid payout claim from the author of github:trevorism/attest/pull/57`
    ])
  })

  it('says there is nothing to do rather than showing an empty result', async () => {
    checkWorkItem.mockResolvedValue({ published: [], claimed: [], declined: [], unclaimed: [] })
    const wrapper = mountClaim()
    await flushPromises()

    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('Nothing to do yet.')
  })

  it('shows why a check failed, and does not tell the board anything changed', async () => {
    checkWorkItem.mockRejectedValue({ response: { data: { message: 'A refresh is already running on preprod' } } })
    const wrapper = mountClaim()
    await flushPromises()

    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('A refresh is already running on preprod')
    expect(wrapper.emitted('checked')).toBeUndefined()
  })

  it('starts over when another bounty is selected', async () => {
    const wrapper = mountClaim()
    await flushPromises()
    wrapper.vm.contribution = 'https://github.com/trevorism/attest/pull/57'
    await wrapper.find('button.sign').trigger('click')
    await flushPromises()
    expect(wrapper.find('pre.comment').exists()).toBe(true)

    await wrapper.setProps({ bounty: { ...BOUNTY, utxo: { txHash: 'bb', outputIndex: 0 } } })
    await flushPromises()

    expect(wrapper.find('pre.comment').exists()).toBe(false)
    expect(wrapper.vm.contribution).toBe('')
  })

  it('keeps what the oracle said when the board reloads the same bounty', async () => {
    checkWorkItem.mockResolvedValue({
      published: [], claimed: [], unclaimed: [],
      declined: [`work:${ITEM_ID} / 3931 is not resolved: the issue is still open`]
    })
    const wrapper = mountClaim()
    await flushPromises()
    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    await wrapper.setProps({ bounty: { ...BOUNTY, utxo: { ...BOUNTY.utxo } } })
    await flushPromises()

    expect(wrapper.find('.reason').text()).toContain('the issue is still open')
  })

  it('says what the oracle is doing while a check runs, since paying out takes a minute or two', async () => {
    let answer
    checkWorkItem.mockReturnValue(new Promise((resolve) => { answer = resolve }))
    const wrapper = mountClaim()
    await flushPromises()

    await wrapper.find('button.check').trigger('click')
    await flushPromises()
    expect(wrapper.find('.waiting').text()).toContain('a minute or two')

    answer({ published: [], claimed: [], declined: [], unclaimed: [] })
    await flushPromises()
    expect(wrapper.find('.waiting').exists()).toBe(false)
  })

  it('tells the board what the check found, so the board can follow a payout to the chain', async () => {
    const outcome = { published: [], claimed: [{ transactionId: 'paytx', accepted: true }], declined: [], unclaimed: [] }
    checkWorkItem.mockResolvedValue(outcome)
    const wrapper = mountClaim()
    await flushPromises()

    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('checked')[0][0]).toEqual(outcome)
  })

  it('never calls an attestation the network refused attested', async () => {
    checkWorkItem.mockResolvedValue({
      published: [{ transactionId: 'feedtx', accepted: false, message: 'BadInputsUTxO' }],
      claimed: [], declined: [], unclaimed: []
    })
    const wrapper = mountClaim()
    await flushPromises()

    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    expect(wrapper.find('.published').exists()).toBe(false)
    expect(wrapper.text()).toContain('The network refused the attestation feedtx: BadInputsUTxO')
  })

  it('reads the resolution again after a check, so the status catches up with the merge', async () => {
    checkWorkItem.mockResolvedValue({ published: [], claimed: [], declined: [], unclaimed: [] })
    const wrapper = mountClaim()
    await flushPromises()
    expect(wrapper.text()).toContain('Not resolved yet')

    fetchWorkResolution.mockResolvedValue(RESOLVED)
    await wrapper.find('button.check').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('Resolved by')
  })
})
