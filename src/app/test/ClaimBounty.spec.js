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

beforeEach(() => {
  prepareClaim.mockReset()
  signAndSubmit.mockReset()
})

describe('ClaimBounty', () => {
  it('sends the bounty reference and the attestation, leaving the feed and funding to the service', async () => {
    prepareClaim.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx1' })
    const wrapper = mountForm()
    wrapper.vm.payloadJson = ATTESTATION

    await wrapper.find('button').trigger('click')
    await flushPromises()

    const request = prepareClaim.mock.calls[0][0]
    expect(request.bountyUtxo).toEqual({ txHash: 'aa', outputIndex: 0 })
    expect(request.payload.feedId).toBe('testsuite:acceptance')
    expect(request.feedUtxo).toBeUndefined()
    expect(request.fundingUtxos).toBeUndefined()
    expect(wrapper.text()).toContain('tx1')
  })

  it('says the service follows the bounty token to the feed', () => {
    expect(mountForm().text()).toContain("following the bounty's own token")
  })

  it('refuses an attestation that is not json', async () => {
    const wrapper = mountForm()
    wrapper.vm.payloadJson = 'pass please'

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('must be the JSON the oracle published')
  })

  it('refuses an attestation missing the fields the validator compares', async () => {
    const wrapper = mountForm()
    wrapper.vm.payloadJson = JSON.stringify({ result: 'pass' })

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('missing a feedId or an observedAt')
  })

  it('says the reward goes to the payee rather than the submitter', () => {
    expect(mountForm().text()).toContain('payee named in the attestation')
  })

  it('takes the bounty from the selected row rather than a pasted transaction hash', async () => {
    prepareClaim.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx1' })
    const wrapper = mountForm({ ...BOUNTY, utxo: { txHash: 'bb', outputIndex: 3 } })
    wrapper.vm.payloadJson = ATTESTATION

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim.mock.calls[0][0].bountyUtxo).toEqual({ txHash: 'bb', outputIndex: 3 })
  })

  it('asks for a selection when no bounty is chosen', async () => {
    const wrapper = mountForm(null)
    wrapper.vm.payloadJson = ATTESTATION

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareClaim).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Select the bounty you are claiming')
  })

  it('tells the board to reload once a claim lands', async () => {
    prepareClaim.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx1' })
    const wrapper = mountForm()
    wrapper.vm.payloadJson = ATTESTATION

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('claimed')).toHaveLength(1)
  })
})
