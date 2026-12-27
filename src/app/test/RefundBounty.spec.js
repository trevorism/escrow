import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import RefundBounty from '../src/components/RefundBounty.vue'
import { prepareRefund, signAndSubmit } from '../src/bounties'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, prepareRefund: vi.fn(), signAndSubmit: vi.fn() }
})

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
}

const EXPIRED = {
  utxo: { txHash: 'aa', outputIndex: 0 },
  lovelace: '5000000',
  feedName: 'testsuite:acceptance',
  required: 'pass',
  expired: true
}

function mountForm(bounty = EXPIRED) {
  return mount(RefundBounty, {
    props: { adapter: { sign: vi.fn() }, address: 'addr_test1funder', network: 'preprod', bounty },
    global: { stubs }
  })
}

beforeEach(() => {
  prepareRefund.mockReset()
  signAndSubmit.mockReset()
})

describe('RefundBounty', () => {
  it('reclaims the selected bounty', async () => {
    prepareRefund.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx9' })
    const wrapper = mountForm()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareRefund.mock.calls[0][0].bountyUtxo).toEqual({ txHash: 'aa', outputIndex: 0 })
    expect(prepareRefund.mock.calls[0][0].funderAddress).toBe('addr_test1funder')
    expect(wrapper.text()).toContain('tx9')
  })

  it('refuses a bounty whose deadline has not passed, rather than building a doomed transaction', async () => {
    const wrapper = mountForm({ ...EXPIRED, expired: false })

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareRefund).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('has not reached its deadline yet')
  })

  it('asks for a selection when no bounty is chosen', async () => {
    const wrapper = mountForm(null)

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(prepareRefund).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Select the bounty you are reclaiming')
  })

  it('tells the board to reload once a refund lands', async () => {
    prepareRefund.mockResolvedValue({ cborHex: '84a3' })
    signAndSubmit.mockResolvedValue({ accepted: true, transactionId: 'tx9' })
    const wrapper = mountForm()

    await wrapper.find('button').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('refunded')).toHaveLength(1)
  })
})
