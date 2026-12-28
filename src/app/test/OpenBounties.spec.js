import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import OpenBounties from '../src/components/OpenBounties.vue'

const stubs = {
  'va-card': { template: '<div><slot /></div>' },
  'va-card-title': { template: '<div><slot /></div>' },
  'va-card-content': { template: '<div><slot /></div>' },
  'va-button': { template: '<button><slot /></button>' },
  'va-alert': { template: '<div class="alert"><slot /></div>' }
}

const OPEN = {
  utxo: { txHash: 'aa'.repeat(32), outputIndex: 0 },
  lovelace: '5000000',
  funderKeyHash: 'cbf1187a',
  feedPolicyId: '78d168b7',
  feedName: 'testsuite:acceptance',
  subjectHex: 'a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4',
  required: 'pass',
  deadline: 1798419877000,
  openedAt: 1798400000000,
  expired: false
}

function mountBoard(props = {}) {
  return mount(OpenBounties, { props: { bounties: [OPEN], ...props }, global: { stubs } })
}

describe('OpenBounties', () => {
  it('shows a bounty with its feed, payout condition and reward in ada', () => {
    const text = mountBoard().text()

    expect(text).toContain('testsuite:acceptance')
    expect(text).toContain('pass')
    expect(text).toContain('5 ADA')
  })

  it('shortens a subject rather than spilling 40 hex characters across the row', () => {
    const text = mountBoard().text()

    expect(text).not.toContain('a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4')
    expect(text).toContain('a1b2c3d4')
  })

  it('marks a bounty past its deadline as expired', () => {
    expect(mountBoard({ bounties: [{ ...OPEN, expired: true }] }).text()).toContain('expired')
  })

  it('emits the bounty that was selected', async () => {
    const wrapper = mountBoard()

    await wrapper.findAll('button').at(-1).trigger('click')

    expect(wrapper.emitted('select')[0][0].utxo.txHash).toBe(OPEN.utxo.txHash)
  })

  it('shows the selected row as selected', () => {
    expect(mountBoard({ selected: OPEN }).text()).toContain('Selected')
  })

  it('says where bounties will appear when there are none, rather than showing an empty table', () => {
    expect(mountBoard({ bounties: [] }).text()).toContain('Nothing is locked here yet')
  })

  it('surfaces a listing failure instead of pretending the board is empty', () => {
    const text = mountBoard({ bounties: [], error: 'Koios is down' }).text()

    expect(text).toContain('Koios is down')
    expect(text).not.toContain('Nothing is locked here yet')
  })

  it('asks the board to reload when refresh is pressed', async () => {
    const wrapper = mountBoard({ bounties: [] })

    await wrapper.find('button').trigger('click')

    expect(wrapper.emitted('refresh')).toHaveLength(1)
  })
})
