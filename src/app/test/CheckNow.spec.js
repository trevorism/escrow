import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import CheckNow from '../src/components/CheckNow.vue'
import { checkWorkItem } from '../src/bounties'
import { ITEM_ID, stubs } from './support'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, checkWorkItem: vi.fn() }
})

function mountCheck() {
  return mount(CheckNow, { props: { network: 'preprod', itemId: ITEM_ID }, global: { stubs } })
}

async function checked(outcome) {
  checkWorkItem.mockResolvedValue(outcome)
  const wrapper = mountCheck()
  await wrapper.find('.check-now').trigger('click')
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  checkWorkItem.mockReset()
})

describe('CheckNow', () => {
  it('asks the oracle about this item on this network, and hands the outcome on', async () => {
    const outcome = { published: [], claimed: [] }

    const wrapper = await checked(outcome)

    expect(checkWorkItem).toHaveBeenCalledWith('preprod', ITEM_ID)
    expect(wrapper.emitted('checked')[0][0]).toEqual(outcome)
  })

  it('says it is waiting on the chain while the oracle works', async () => {
    checkWorkItem.mockReturnValue(new Promise(() => {}))
    const wrapper = mountCheck()

    await wrapper.find('.check-now').trigger('click')

    expect(wrapper.find('.waiting').text()).toContain('a minute or two')
  })

  it('links the attestation and the payout it made', async () => {
    const wrapper = await checked({ published: [{ transactionId: 'pub-tx', accepted: true }], claimed: [{ transactionId: 'claim-tx' }] })

    expect(wrapper.find('.attested a').attributes('href')).toBe('https://preprod.cardanoscan.io/transaction/pub-tx')
    expect(wrapper.find('.paid a').attributes('href')).toBe('https://preprod.cardanoscan.io/transaction/claim-tx')
  })

  it("tells the solver why the oracle declined, keeping only this item's reasons when it gave some", async () => {
    const wrapper = await checked({
      published: [],
      declined: [`work:${ITEM_ID} has no qualifying payout claim`, 'work:1 is someone else’s'],
      unclaimed: ['the claim is not built yet']
    })

    expect(wrapper.findAll('.reason').map((reason) => reason.text())).toEqual([
      `work:${ITEM_ID} has no qualifying payout claim`,
      'the claim is not built yet'
    ])
  })

  it('reports an attestation the network refused', async () => {
    const wrapper = await checked({ published: [{ transactionId: 'pub-tx', accepted: false, message: 'BadInputsUTxO' }] })

    expect(wrapper.find('.reason').text()).toBe('The network refused the attestation pub-tx: BadInputsUTxO')
  })

  it('says plainly when there is nothing to pay yet', async () => {
    const wrapper = await checked({ published: [], declined: [], claimed: [] })

    expect(wrapper.find('.reason').text()).toBe('The oracle found nothing to pay yet.')
  })

  it('shows why the check failed', async () => {
    checkWorkItem.mockRejectedValue({ response: { data: { message: 'The oracle could not check work item: it answered 503' } } })
    const wrapper = mountCheck()

    await wrapper.find('.check-now').trigger('click')
    await flushPromises()

    expect(wrapper.find('.problem').text()).toContain('it answered 503')
    expect(wrapper.emitted('checked')).toBeUndefined()
  })
})
