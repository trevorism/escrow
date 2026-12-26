import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import LockBounty from '../src/components/LockBounty.vue'
import { prepareLock, signAndSubmit } from '../src/bounties'

vi.mock('../src/bounties', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, prepareLock: vi.fn(), signAndSubmit: vi.fn() }
})

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-input': { template: '<input />', props: ['modelValue'] },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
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
