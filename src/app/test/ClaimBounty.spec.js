import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import ClaimBounty from '../src/components/ClaimBounty.vue'
import { prepareClaim, signAndSubmit } from '../src/bounties'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, prepareClaim: vi.fn(), signAndSubmit: vi.fn() }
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

const BOUNTY = {
  utxo: { txHash: 'aa', outputIndex: 0 },
  lovelace: '50000000',
  feedName: 'testsuite:acceptance',
  required: 'pass',
  expired: false
}

function mountForm(bounty = BOUNTY) {
  return mount(ClaimBounty, {
    props: { adapter: { sign: vi.fn() }, address: 'addr_test1claimant', network: 'preprod', bounty },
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
  signAndSubmit.mockReset()
  prepareClaim.mockResolvedValue({ cborHex: '84a3' })
  signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx1' })
})

describe('ClaimBounty', () => {
  it('sends only the bounty reference, leaving the attestation, feed and funding to the service', async () => {
    const wrapper = mountForm()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    const request = prepareClaim.mock.calls[0][0]
    expect(request.bountyUtxo).toEqual({ txHash: 'aa', outputIndex: 0 })
    expect(request.payload).toBeUndefined()
    expect(request.feedUtxo).toBeUndefined()
    expect(request.fundingUtxos).toBeUndefined()
    expect(wrapper.text()).toContain('tx1')
  })

  it('needs no pasted attestation to claim', async () => {
    const wrapper = mountForm()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('tx1')
  })

  it('hides the attestation box until it is asked for', async () => {
    const wrapper = mountForm()
    expect(wrapper.find('input[type="checkbox"]').exists()).toBe(true)
    expect(wrapper.findAll('input').length).toBe(1)

    wrapper.vm.pastingPayload = true
    await flushPromises()

    expect(wrapper.findAll('input').length).toBe(2)
  })

  it('still sends a pasted attestation when one is given', async () => {
    const wrapper = pasting(mountForm(), ATTESTATION)

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim.mock.calls[0][0].payload.feedId).toBe('testsuite:acceptance')
  })

  it('says the attestation is read from the transaction that published it', () => {
    expect(mountForm().text()).toContain('from the transaction that published it')
  })

  it('says the service follows the bounty token to the feed', () => {
    expect(mountForm().text()).toContain("following the bounty's own token")
  })

  it('refuses a pasted attestation that is not json', async () => {
    const wrapper = pasting(mountForm(), 'pass please')

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('must be the JSON the oracle published')
  })

  it('refuses a pasted attestation missing the fields the validator compares', async () => {
    const wrapper = pasting(mountForm(), JSON.stringify({ result: 'pass' }))

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('missing a feedId or an observedAt')
  })

  it('says the reward goes to the payee rather than the submitter', () => {
    expect(mountForm().text()).toContain('payee named in the attestation')
  })

  it('takes the bounty from the selected row rather than a pasted transaction hash', async () => {
    const wrapper = mountForm({ ...BOUNTY, utxo: { txHash: 'bb', outputIndex: 3 } })

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim.mock.calls[0][0].bountyUtxo).toEqual({ txHash: 'bb', outputIndex: 3 })
  })

  it('asks for a selection when no bounty is chosen', async () => {
    const wrapper = mountForm(null)

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Select the bounty you are claiming')
  })

  it('tells the board to reload once a claim lands', async () => {
    const wrapper = mountForm()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('claimed')).toHaveLength(1)
  })

  it('surfaces the service asking for a payload when the feed published none', async () => {
    prepareClaim.mockRejectedValue({
      response: { data: { message: 'The transaction holding this feed output (bb) published no attestation' } }
    })
    const wrapper = mountForm()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('published no attestation')
  })
})
