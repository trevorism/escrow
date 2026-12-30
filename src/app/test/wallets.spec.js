import { describe, it, expect, beforeEach, afterEach } from 'vitest'
import { availableWallets, cip30AddressToBech32, paymentKeyHashOf } from '../src/wallets'
import { PAYEE, PAYEE_KEY_HASH } from './fixtures'

const ENTERPRISE_TESTNET_HEX = '609493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e'
const ENTERPRISE_MAINNET_HEX = '619493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e'

function fakeWallet(name, overrides = {}) {
  return {
    name,
    apiVersion: '0.1.0',
    enable: () => Promise.resolve({
      getNetworkId: () => Promise.resolve(0),
      getChangeAddress: () => Promise.resolve(ENTERPRISE_TESTNET_HEX),
      signTx: () => Promise.resolve('a100'),
      ...overrides
    })
  }
}

beforeEach(() => {
  window.cardano = {}
})

afterEach(() => {
  delete window.cardano
})

describe('cip30AddressToBech32', () => {
  it('reads the network out of the address header', () => {
    expect(cip30AddressToBech32(ENTERPRISE_TESTNET_HEX).startsWith('addr_test1')).toBe(true)
    expect(cip30AddressToBech32(ENTERPRISE_MAINNET_HEX).startsWith('addr1')).toBe(true)
  })

  it('unwraps a cbor bytestring header when a wallet leaves one on', () => {
    const wrapped = '581d' + ENTERPRISE_TESTNET_HEX

    expect(cip30AddressToBech32(wrapped)).toBe(cip30AddressToBech32(ENTERPRISE_TESTNET_HEX))
  })
})

describe('availableWallets', () => {
  it('finds nothing when no extension has injected itself', () => {
    expect(availableWallets()).toEqual([])
  })

  it('discovers any wallet that follows cip-30 without naming it', () => {
    window.cardano = { lace: fakeWallet('Lace'), eternl: fakeWallet('Eternl') }

    expect(availableWallets().map((w) => w.label).sort()).toEqual(['Eternl', 'Lace'])
  })

  it('skips keys on window.cardano that are not wallets', () => {
    window.cardano = { lace: fakeWallet('Lace'), enable: () => {}, somethingElse: { apiVersion: '1' } }

    expect(availableWallets().map((w) => w.id)).toEqual(['lace'])
  })

  it('reports the address and network the wallet is on', async () => {
    window.cardano = { lace: fakeWallet('Lace') }

    const session = await availableWallets()[0].connect()

    expect(session.mainnet).toBe(false)
    expect(session.address.startsWith('addr_test1')).toBe(true)
  })

  it('still connects when the wallet will not share an address', async () => {
    window.cardano = { lace: fakeWallet('Lace', { getChangeAddress: () => Promise.reject(new Error('no')) }) }

    const session = await availableWallets()[0].connect()

    expect(session.address).toBe(null)
  })

  it('asks for a partial signature, since the body also carries a script witness', async () => {
    let seenPartialFlag = null
    window.cardano = {
      lace: fakeWallet('Lace', {
        signTx: (cbor, partial) => {
          seenPartialFlag = partial
          return Promise.resolve('a100')
        }
      })
    }
    const adapter = availableWallets()[0]
    await adapter.connect()

    await adapter.sign('84a3')

    expect(seenPartialFlag).toBe(true)
  })
})

describe('paymentKeyHashOf', () => {
  it('reads the payment key hash out of a base address, matching the key that signs for it', () => {
    expect(paymentKeyHashOf(PAYEE)).toBe(PAYEE_KEY_HASH)
  })

  it('reads it out of an enterprise address too', () => {
    expect(paymentKeyHashOf(cip30AddressToBech32(ENTERPRISE_TESTNET_HEX))).toBe(ENTERPRISE_TESTNET_HEX.slice(2))
  })

  it('finds no key behind a script address, a stake address or something that is not an address', () => {
    expect(paymentKeyHashOf('addr_test1wq3y6ezg0gw5pfwpklx259xrgh35cjfy8r3lutuftyavurs2a0ygf')).toBe(null)
    expect(paymentKeyHashOf('stake_test1uzm5txe0mvatr3d3q5gwqepm9eqpcdwy3zl6dtk7sj3sy5gx4v2ld')).toBe(null)
    expect(paymentKeyHashOf('not an address')).toBe(null)
  })
})
