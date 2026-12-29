import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import BountyAction from '../src/components/BountyAction.vue'
import WorkClaim from '../src/components/WorkClaim.vue'
import { prepareClaim, prepareRefund, signAndSubmit, fetchWorkResolution } from '../src/bounties'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return {
    ...actual,
    prepareClaim: vi.fn(),
    prepareRefund: vi.fn(),
    signAndSubmit: vi.fn(),
    fetchWorkResolution: vi.fn(),
    checkWorkItem: vi.fn()
  }
})

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-input': { template: '<input />', props: ['modelValue'] },
  'va-checkbox': { template: '<input type="checkbox" />', props: ['modelValue'] },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
}

const ATTESTATION = JSON.stringify({
  feedId: 'testsuite:acceptance',
  subjectHex: '1f0c2a9b',
  result: 'pass',
  payeeAddress: 'addr_test1payee',
  observedAt: 1767139200000,
  nonceHex: '0102030405060708'
})

const LIVE = {
  utxo: { txHash: 'aa', outputIndex: 0 },
  lovelace: '50000000',
  feedName: 'testsuite:acceptance',
  required: 'pass',
  expired: false
}

const EXPIRED = { ...LIVE, expired: true }

const WORK = {
  ...LIVE,
  feedName: 'work:917267905328938830',
  subjectHex: '393137323637393035333238393338383330',
  required: 'resolved',
  workItem: { id: '917267905328938830', title: 'Retry a refused claim', url: 'https://github.com/trevorism/attest/issues/42' }
}

function mountPanel(bounty = LIVE) {
  return mount(BountyAction, {
    props: { adapter: { sign: vi.fn() }, address: 'addr_test1me', network: 'preprod', bounty },
    global: { stubs }
  })
}

function pasting(wrapper, json) {
  wrapper.vm.pastingPayload = true
  wrapper.vm.payloadJson = json
  return wrapper
}

beforeEach(() => {
  prepareClaim.mockReset()
  prepareRefund.mockReset()
  signAndSubmit.mockReset()
  fetchWorkResolution.mockReset()
  fetchWorkResolution.mockResolvedValue(null)
  prepareClaim.mockResolvedValue({ cborHex: '84a3' })
  prepareRefund.mockResolvedValue({ cborHex: '84a3' })
  signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx1' })
})

describe('BountyAction', () => {
  it('shows nothing at all until a bounty is selected', () => {
    const wrapper = mountPanel(null)

    expect(wrapper.find('button').exists()).toBe(false)
    expect(wrapper.text()).toBe('')
  })

  it('offers a claim on a bounty whose deadline is still ahead', async () => {
    const wrapper = mountPanel()

    expect(wrapper.text()).toContain('Claim this bounty')
    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).toHaveBeenCalledTimes(1)
    expect(prepareRefund).not.toHaveBeenCalled()
  })

  it('offers a reclaim on a bounty whose deadline has passed', async () => {
    const wrapper = mountPanel(EXPIRED)

    expect(wrapper.text()).toContain('Take this bounty back')
    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareRefund).toHaveBeenCalledTimes(1)
    expect(prepareClaim).not.toHaveBeenCalled()
  })

  it('never offers the impossible action, so neither can be refused for the wrong phase', () => {
    expect(mountPanel().text()).not.toContain('Reclaim and sign')
    expect(mountPanel(EXPIRED).text()).not.toContain('Claim and sign')
  })

  it('sends only the bounty reference, leaving the attestation, feed and funding to the service', async () => {
    const wrapper = mountPanel()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    const request = prepareClaim.mock.calls[0][0]
    expect(request.bountyUtxo).toEqual({ txHash: 'aa', outputIndex: 0 })
    expect(request.claimantAddress).toBe('addr_test1me')
    expect(request.payload).toBeUndefined()
    expect(request.feedUtxo).toBeUndefined()
    expect(request.fundingUtxos).toBeUndefined()
    expect(wrapper.text()).toContain('tx1')
  })

  it('reclaims with the funder address rather than the claimant one', async () => {
    const wrapper = mountPanel(EXPIRED)

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareRefund.mock.calls[0][0].funderAddress).toBe('addr_test1me')
    expect(prepareRefund.mock.calls[0][0].bountyUtxo).toEqual({ txHash: 'aa', outputIndex: 0 })
    expect(wrapper.text()).toContain('Reclaimed.')
  })

  it('hides the attestation box until it is asked for', async () => {
    const wrapper = mountPanel()
    expect(wrapper.find('input[type="checkbox"]').exists()).toBe(true)
    expect(wrapper.findAll('input').length).toBe(1)

    wrapper.vm.pastingPayload = true
    await flushPromises()

    expect(wrapper.findAll('input').length).toBe(2)
  })

  it('does not offer to paste an attestation into a reclaim, which reads none', () => {
    expect(mountPanel(EXPIRED).find('input[type="checkbox"]').exists()).toBe(false)
  })

  it('still sends a pasted attestation when one is given', async () => {
    const wrapper = pasting(mountPanel(), ATTESTATION)

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim.mock.calls[0][0].payload.feedId).toBe('testsuite:acceptance')
  })

  it('refuses a pasted attestation that is not json', async () => {
    const wrapper = pasting(mountPanel(), 'pass please')

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('must be the JSON the oracle published')
  })

  it('refuses a pasted attestation missing the fields the validator compares', async () => {
    const wrapper = pasting(mountPanel(), JSON.stringify({ result: 'pass' }))

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('missing a feedId or an observedAt')
  })

  it('says the reward goes to the payee rather than the submitter', () => {
    expect(mountPanel().text()).toContain('payee named in the attestation')
    expect(mountPanel().text()).toContain('from the transaction that published it')
    expect(mountPanel().text()).toContain("following the bounty's own token")
  })

  it('says why a reclaim is the only thing left on an expired bounty', () => {
    expect(mountPanel(EXPIRED).text()).toContain('no attestation can settle it now')
  })

  it('names what is being settled without making the funder read the table again', () => {
    expect(mountPanel().text()).toContain('testsuite:acceptance')
    expect(mountPanel().text()).toContain('50 ADA')
    expect(mountPanel().text()).toContain('pays on pass')
  })

  it('tells the board to reload once either action lands', async () => {
    const claimed = mountPanel()
    await claimed.find('button').trigger('click')
    await flushPromises()

    const reclaimed = mountPanel(EXPIRED)
    await reclaimed.find('button').trigger('click')
    await flushPromises()

    expect(claimed.emitted('settled')).toHaveLength(1)
    expect(reclaimed.emitted('settled')).toHaveLength(1)
    expect(claimed.emitted('settled')[0][0]).toEqual({ kind: 'claim', transactionId: 'tx1', utxo: LIVE.utxo })
    expect(reclaimed.emitted('settled')[0][0].kind).toBe('refund')
  })

  it('treats a node refusal as a failure rather than a success', async () => {
    signAndSubmit.mockResolvedValue({ accepted: false, message: 'ValueNotConservedUTxO' })
    const wrapper = mountPanel()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('ValueNotConservedUTxO')
    expect(wrapper.text()).not.toContain('Claimed.')
  })

  it('surfaces the service asking for a payload when the feed published none', async () => {
    prepareClaim.mockRejectedValue({
      response: { data: { message: 'The transaction holding this feed output (bb) published no attestation' } }
    })
    const wrapper = mountPanel()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('published no attestation')
  })

  it('clears a finished transaction when the selection moves to another bounty', async () => {
    const wrapper = mountPanel()
    await wrapper.find('button').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('tx1')

    await wrapper.setProps({ bounty: { ...LIVE, utxo: { txHash: 'bb', outputIndex: 1 } } })
    await flushPromises()

    expect(wrapper.text()).not.toContain('tx1')
  })

  it('sends the solver of a work bounty to the claim page, since only the oracle can claim it', async () => {
    const wrapper = mountPanel(WORK)
    await flushPromises()

    expect(wrapper.findComponent(WorkClaim).exists()).toBe(true)
    expect(wrapper.text()).toContain('Get paid for this work')
    expect(wrapper.text()).not.toContain('Claim and sign')
  })

  it('still lets the funder take back a work bounty nobody earned by the deadline', async () => {
    const wrapper = mountPanel({ ...WORK, expired: true })
    await flushPromises()

    expect(wrapper.findComponent(WorkClaim).exists()).toBe(false)
    expect(wrapper.text()).toContain('Take this bounty back')
  })

  it('tells the board to reload once the oracle has checked a work item', async () => {
    const wrapper = mountPanel(WORK)
    await flushPromises()

    const outcome = { published: [], claimed: [{ transactionId: 'paytx', accepted: true }] }
    wrapper.findComponent(WorkClaim).vm.$emit('checked', outcome)

    expect(wrapper.emitted('checked')[0][0]).toEqual(outcome)
  })

  it('keeps a finished claim on screen when the board reloads the same bounty', async () => {
    const wrapper = mountPanel()
    await wrapper.find('button').trigger('click')
    await flushPromises()

    await wrapper.setProps({ bounty: { ...LIVE, utxo: { ...LIVE.utxo } } })
    await flushPromises()

    expect(wrapper.text()).toContain('tx1')
  })
})
