import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import SolvePanel from '../src/components/SolvePanel.vue'
import { MARKET, createMarket } from '../src/market'
import { PAYEE, stubs, workItem } from './support'

const MAINNET = 'addr1qx2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3n0d3vllmyqwsx5wktcd8cc3sq835lu7drv2xwl2wywfgse35a3x'
const walletPicker = {
  name: 'WalletConnect',
  emits: ['connected'],
  template: `<div class="picker"><button class="pick" @click="$emit('connected', { address: '${PAYEE}' })">Lace</button></div>`
}

let market
let writeText

function mountPanel(network = 'preprod') {
  return mount(SolvePanel, {
    props: { item: workItem({ ref: 'github:trevorism/docket#5', url: 'https://github.com/trevorism/docket/issues/5' }), network },
    global: { stubs: { ...stubs, WalletConnect: walletPicker }, provide: { [MARKET]: market } }
  })
}

async function typeAddress(wrapper, address) {
  await wrapper.find('.payout-address input').setValue(address)
}

beforeEach(() => {
  market = createMarket()
  writeText = vi.fn(() => Promise.resolve())
  Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
})

afterEach(() => {
  delete navigator.clipboard
})

describe('SolvePanel', () => {
  it('tells the solver where to send their pull request', () => {
    const wrapper = mountPanel()

    expect(wrapper.text()).toContain('Open a pull request to trevorism/docket that resolves trevorism/docket#5')
    expect(wrapper.find('a').attributes('href')).toBe('https://github.com/trevorism/docket/issues/5')
  })

  it('hands over nothing to paste until the address is one the oracle can pay', async () => {
    const wrapper = mountPanel()
    expect(wrapper.find('.ready').exists()).toBe(false)

    await typeAddress(wrapper, MAINNET)

    expect(wrapper.find('.ready').exists()).toBe(false)
    expect(wrapper.find('.messages').text()).toBe('A preprod address starts with addr_test1')
  })

  it('writes both lines the pull request needs, ready to copy', async () => {
    const wrapper = mountPanel()

    await typeAddress(wrapper, PAYEE)
    await wrapper.find('.copy-lines').trigger('click')
    await flushPromises()

    expect(wrapper.find('.lines').text()).toBe(`Closes trevorism/docket#5\n\npayout: ${PAYEE}`)
    expect(writeText).toHaveBeenCalledWith(`Closes trevorism/docket#5\n\npayout: ${PAYEE}`)
    expect(wrapper.find('.copy-lines').text()).toBe('Copied')
  })

  it('copies the payout line alone, for a pull request that is already open', async () => {
    const wrapper = mountPanel()

    await typeAddress(wrapper, PAYEE)
    await wrapper.find('.copy-line').trigger('click')
    await flushPromises()

    expect(writeText).toHaveBeenCalledWith(`payout: ${PAYEE}`)
  })

  it('starts from the connected wallet, since that is usually where the solver wants paying', () => {
    market.connected({ label: 'Lace', address: PAYEE })

    const wrapper = mountPanel()

    expect(wrapper.find('.payout-address input').element.value).toBe(PAYEE)
    expect(wrapper.find('.lines').text()).toContain(`payout: ${PAYEE}`)
    expect(wrapper.find('.use-wallet').exists()).toBe(false)
  })

  it('offers the wallet address back after the solver typed another', async () => {
    market.connected({ label: 'Lace', address: PAYEE })
    const wrapper = mountPanel()

    await typeAddress(wrapper, 'addr_test1other')
    await wrapper.find('.use-wallet').trigger('click')

    expect(wrapper.find('.payout-address input').element.value).toBe(PAYEE)
  })

  it('fills the address from a wallet the solver connects on the spot', async () => {
    const wrapper = mountPanel()

    await wrapper.find('.fill-from-wallet').trigger('click')
    await wrapper.find('.pick').trigger('click')

    expect(wrapper.find('.payout-address input').element.value).toBe(PAYEE)
    expect(wrapper.find('.picker').exists()).toBe(false)
  })

  it('asks for a mainnet address on mainnet', async () => {
    const wrapper = mountPanel('mainnet')

    await typeAddress(wrapper, MAINNET)

    expect(wrapper.find('.lines').text()).toContain(`payout: ${MAINNET}`)
  })
})
