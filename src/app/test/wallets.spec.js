import { describe, it, expect, beforeEach, afterEach } from 'vitest'
import {
  MAX_FUNDING_COINS, availableWallets, cborUnsigned, cip30AddressToBech32, coinOf, paymentKeyHashOf, utxoReferenceOf
} from '../src/wallets'
import { PAYEE, PAYEE_KEY_HASH } from './fixtures'

const ENTERPRISE_TESTNET_HEX = '609493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e'
const ENTERPRISE_MAINNET_HEX = '619493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e'
const OTHER_ENTERPRISE_TESTNET_HEX = '6032c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc'

const TWENTY_ADA = '1a01312d00'
const POLICY = 'ab'.repeat(28)

function unspentOutputHex(txHashByte, indexCbor, valueCbor = TWENTY_ADA) {
  return '8282' + '5820' + txHashByte.repeat(32) + indexCbor + '82' + '581d' + ENTERPRISE_TESTNET_HEX + valueCbor
}

function babbageOutputHex(txHashByte, indexCbor, valueCbor) {
  return '8282' + '5820' + txHashByte.repeat(32) + indexCbor + 'a2' + '00' + '581d' + ENTERPRISE_TESTNET_HEX + '01' + valueCbor
}

function worth(ada) {
  return cborUnsigned(ada * 1_000_000)
}

async function connectedAdapter(overrides) {
  window.cardano = { lace: fakeWallet('Lace', overrides) }
  const adapter = availableWallets()[0]
  await adapter.connect()
  return adapter
}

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

  it('collects every address the wallet will name, change address first, without repeats', async () => {
    window.cardano = {
      eternl: fakeWallet('Eternl', {
        getChangeAddress: () => Promise.resolve(OTHER_ENTERPRISE_TESTNET_HEX),
        getUsedAddresses: () => Promise.resolve([ENTERPRISE_TESTNET_HEX, OTHER_ENTERPRISE_TESTNET_HEX]),
        getUnusedAddresses: () => Promise.resolve([OTHER_ENTERPRISE_TESTNET_HEX])
      })
    }

    const session = await availableWallets()[0].connect()

    expect(session.addresses).toEqual([
      cip30AddressToBech32(OTHER_ENTERPRISE_TESTNET_HEX),
      cip30AddressToBech32(ENTERPRISE_TESTNET_HEX)
    ])
  })

  it('makes do with the change address when the wallet lists no others', async () => {
    window.cardano = { lace: fakeWallet('Lace', { getUsedAddresses: () => Promise.reject(new Error('refused')) }) }

    const session = await availableWallets()[0].connect()

    expect(session.addresses).toEqual([cip30AddressToBech32(ENTERPRISE_TESTNET_HEX)])
  })

  it('asks the wallet for coins worth the amount, and offers the largest first until they cover it', async () => {
    let asked = null
    const adapter = await connectedAdapter({
      getUtxos: (amount) => {
        asked = amount
        return Promise.resolve([
          unspentOutputHex('d1', '00', worth(3)),
          unspentOutputHex('d2', '00', worth(8)),
          unspentOutputHex('d3', '00', worth(1)),
          unspentOutputHex('d4', '00', worth(5))
        ])
      }
    })

    const coins = await adapter.coins(10_000_000)

    expect(asked).toBe(cborUnsigned(10_000_000))
    expect(coins).toEqual([{ txHash: 'd2'.repeat(32), outputIndex: 0 }, { txHash: 'd4'.repeat(32), outputIndex: 0 }])
  })

  it('asks for enough to cover a fee and collateral when no amount is named', async () => {
    let asked = null
    const adapter = await connectedAdapter({
      getUtxos: (amount) => {
        asked = amount
        return Promise.resolve([unspentOutputHex('dd', '01')])
      }
    })

    expect(await adapter.coins()).toEqual([{ txHash: 'dd'.repeat(32), outputIndex: 1 }])
    expect(asked).toBe(cborUnsigned(5_000_000))
  })

  it('never offers more coins than the service takes', async () => {
    const dust = Array.from({ length: 12 }, (_, index) => unspentOutputHex('dd', index.toString(16).padStart(2, '0').replace(/^/, '18'), worth(1)))
    const adapter = await connectedAdapter({ getUtxos: () => Promise.resolve(dust) })

    expect(await adapter.coins(50_000_000)).toHaveLength(MAX_FUNDING_COINS)
  })

  it('offers coins whose value it cannot read only after the ones it can', async () => {
    const unreadable = '8282' + '5820' + 'd9'.repeat(32) + '00' + '9f' + '581d' + ENTERPRISE_TESTNET_HEX + TWENTY_ADA + 'ff'
    const adapter = await connectedAdapter({
      getUtxos: () => Promise.resolve([unreadable, unspentOutputHex('d1', '00', worth(2))])
    })

    expect(await adapter.coins(30_000_000)).toEqual([
      { txHash: 'd1'.repeat(32), outputIndex: 0 },
      { txHash: 'd9'.repeat(32), outputIndex: 0 }
    ])
  })

  it('finds no coins when the wallet cannot cover the amount', async () => {
    const adapter = await connectedAdapter({ getUtxos: () => Promise.resolve(null) })

    expect(await adapter.coins(50_000_000)).toEqual([])
  })

  it('asks for collateral on its own, through the older experimental call if need be, or goes without', async () => {
    const current = await connectedAdapter({ getCollateral: () => Promise.resolve([unspentOutputHex('ee', '00')]) })
    expect(await current.collateral()).toEqual([{ txHash: 'ee'.repeat(32), outputIndex: 0 }])

    const older = await connectedAdapter({
      getCollateral: () => Promise.resolve([]),
      experimental: { getCollateral: () => Promise.resolve([unspentOutputHex('ee', '02')]) }
    })
    expect(await older.collateral()).toEqual([{ txHash: 'ee'.repeat(32), outputIndex: 2 }])

    const without = await connectedAdapter({})
    expect(await without.collateral()).toEqual([])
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

describe('utxoReferenceOf', () => {
  it('reads which transaction output a wallet coin is', () => {
    expect(utxoReferenceOf(unspentOutputHex('dd', '01'))).toEqual({ txHash: 'dd'.repeat(32), outputIndex: 1 })
  })

  it('reads output indexes that take more than one byte', () => {
    expect(utxoReferenceOf(unspentOutputHex('dd', '182a')).outputIndex).toBe(42)
    expect(utxoReferenceOf(unspentOutputHex('dd', '190100')).outputIndex).toBe(256)
  })

  it('refuses something that is not a coin', () => {
    expect(() => utxoReferenceOf('a100')).toThrow('cannot read')
    expect(() => utxoReferenceOf('8282' + '5810' + 'dd'.repeat(16) + '00')).toThrow('cannot read')
  })
})

describe('coinOf', () => {
  it('reads what a coin is worth alongside which output it is', () => {
    expect(coinOf(unspentOutputHex('dd', '01'))).toEqual({ txHash: 'dd'.repeat(32), outputIndex: 1, lovelace: 20_000_000 })
  })

  it('reads the ada out of a coin that also carries tokens', () => {
    const withTokens = '82' + worth(10) + 'a1' + '581c' + POLICY + 'a1' + '44' + 'cafe0001' + '01'
    expect(coinOf(unspentOutputHex('dd', '01', withTokens)).lovelace).toBe(10_000_000)
  })

  it('reads coins written in the newer keyed output shape', () => {
    expect(coinOf(babbageOutputHex('dd', '00', worth(7))).lovelace).toBe(7_000_000)
  })

  it('reads amounts too large for four bytes', () => {
    expect(coinOf(unspentOutputHex('dd', '00', '1b000000012a05f200')).lovelace).toBe(5_000_000_000)
  })

  it('still names the output when it cannot read what the coin is worth', () => {
    const unreadable = '8282' + '5820' + 'dd'.repeat(32) + '03' + '9f' + 'ff'
    expect(coinOf(unreadable)).toEqual({ txHash: 'dd'.repeat(32), outputIndex: 3, lovelace: null })
  })
})

describe('cborUnsigned', () => {
  it('encodes an amount of lovelace the way cip-30 expects a value', () => {
    expect(cborUnsigned(5_000_000)).toBe('1a004c4b40')
    expect(cborUnsigned(5_000_000_000)).toBe('1b000000012a05f200')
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
