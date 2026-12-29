import { describe, it, expect, beforeEach, afterEach } from 'vitest'
import { availableWallets, cip30AddressToBech32 } from '../src/wallets'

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

  it('signs a message with the very address it shared, without the cbor header some wallets add', async () => {
    const signed = { signature: '845846a2', key: 'a4010103' }
    let seen = null
    window.cardano = {
      lace: fakeWallet('Lace', {
        getChangeAddress: () => Promise.resolve('581d' + ENTERPRISE_TESTNET_HEX),
        signData: (address, payload) => {
          seen = { address, payload }
          return Promise.resolve(signed)
        }
      })
    }
    const adapter = availableWallets()[0]
    await adapter.connect()

    const result = await adapter.signData('76312061')

    expect(seen).toEqual({ address: ENTERPRISE_TESTNET_HEX, payload: '76312061' })
    expect(result).toEqual(signed)
  })

  it('says so when a wallet cannot sign messages, instead of failing somewhere deeper', async () => {
    window.cardano = { lace: fakeWallet('Lace') }
    const adapter = availableWallets()[0]
    await adapter.connect()

    await expect(adapter.signData('76312061')).rejects.toThrow('cannot sign a message')
  })

  it('will not sign a message before it knows which address to sign with', async () => {
    window.cardano = {
      lace: fakeWallet('Lace', {
        getChangeAddress: () => Promise.reject(new Error('no')),
        signData: () => Promise.resolve({})
      })
    }
    const adapter = availableWallets()[0]
    await adapter.connect()

    await expect(adapter.signData('76312061')).rejects.toThrow('cannot sign a message')
  })
})
