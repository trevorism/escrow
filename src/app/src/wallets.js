import { bech32 } from 'bech32'

export const MAX_FUNDING_COINS = 10
export const MAX_COLLATERAL_COINS = 3
const FEE_AND_COLLATERAL_LOVELACE = 5_000_000
const CBOR_UNSIGNED = 0
const CBOR_BYTES = 2
const CBOR_ARRAY = 4
const CBOR_MAP = 5
const OUTPUT_ADDRESS_KEY = 0
const OUTPUT_VALUE_KEY = 1
const TRANSACTION_HASH_BYTES = 32
const LARGEST_FOUR_BYTE_UNSIGNED = 0xffffffff
const UNREADABLE_COIN = 'The wallet described a coin in a shape this page cannot read'

function hexToBytes(hex) {
  const clean = hex.startsWith('0x') ? hex.slice(2) : hex
  const out = new Uint8Array(clean.length / 2)
  for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.substr(i * 2, 2), 16)
  return out
}

function bytesToHex(bytes) {
  return Array.from(bytes)
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('')
}

export function addressBytesHex(hex) {
  const clean = hex.startsWith('0x') ? hex.slice(2) : hex
  return clean.length > 4 && clean.slice(0, 2).toLowerCase() === '58' ? clean.slice(4) : clean
}

export function cip30AddressToBech32(hex) {
  const bytes = hexToBytes(addressBytesHex(hex))
  const prefix = (bytes[0] & 0x0f) === 0x01 ? 'addr' : 'addr_test'
  return bech32.encode(prefix, bech32.toWords(bytes), 1000)
}

export function cborUnsigned(value) {
  return value > LARGEST_FOUR_BYTE_UNSIGNED
    ? '1b' + BigInt(value).toString(16).padStart(16, '0')
    : '1a' + value.toString(16).padStart(8, '0')
}

function cborHead(bytes, at, expectedMajor) {
  const initial = bytes[at]
  const major = initial >> 5
  const info = initial & 0x1f
  if (major !== expectedMajor) {
    throw new Error(UNREADABLE_COIN)
  }
  if (info < 24) {
    return { value: info, next: at + 1 }
  }
  const width = { 24: 1, 25: 2, 26: 4, 27: 8 }[info]
  if (!width) {
    throw new Error(UNREADABLE_COIN)
  }
  let value = 0
  for (let i = 1; i <= width; i++) value = value * 256 + bytes[at + i]
  return { value, next: at + 1 + width }
}

function majorAt(bytes, at) {
  return bytes[at] >> 5
}

function afterBytes(bytes, at) {
  const head = cborHead(bytes, at, CBOR_BYTES)
  return head.next + head.value
}

function expectKey(bytes, at, key) {
  const head = cborHead(bytes, at, CBOR_UNSIGNED)
  if (head.value !== key) {
    throw new Error(UNREADABLE_COIN)
  }
  return head.next
}

function lovelaceInValue(bytes, at) {
  if (majorAt(bytes, at) === CBOR_ARRAY) {
    return cborHead(bytes, cborHead(bytes, at, CBOR_ARRAY).next, CBOR_UNSIGNED).value
  }
  return cborHead(bytes, at, CBOR_UNSIGNED).value
}

function lovelaceInOutput(bytes, at) {
  if (majorAt(bytes, at) === CBOR_MAP) {
    const addressAt = expectKey(bytes, cborHead(bytes, at, CBOR_MAP).next, OUTPUT_ADDRESS_KEY)
    return lovelaceInValue(bytes, expectKey(bytes, afterBytes(bytes, addressAt), OUTPUT_VALUE_KEY))
  }
  return lovelaceInValue(bytes, afterBytes(bytes, cborHead(bytes, at, CBOR_ARRAY).next))
}

function readInput(bytes) {
  const pair = cborHead(bytes, 0, CBOR_ARRAY)
  const input = cborHead(bytes, pair.next, CBOR_ARRAY)
  const hash = cborHead(bytes, input.next, CBOR_BYTES)
  if (hash.value !== TRANSACTION_HASH_BYTES) {
    throw new Error(UNREADABLE_COIN)
  }
  const index = cborHead(bytes, hash.next + TRANSACTION_HASH_BYTES, CBOR_UNSIGNED)
  return {
    reference: { txHash: bytesToHex(bytes.slice(hash.next, hash.next + TRANSACTION_HASH_BYTES)), outputIndex: index.value },
    outputAt: index.next
  }
}

export function utxoReferenceOf(unspentOutputHex) {
  return readInput(hexToBytes(unspentOutputHex)).reference
}

export function coinOf(unspentOutputHex) {
  const bytes = hexToBytes(unspentOutputHex)
  const { reference, outputAt } = readInput(bytes)
  try {
    return { ...reference, lovelace: lovelaceInOutput(bytes, outputAt) }
  } catch (e) {
    return { ...reference, lovelace: null }
  }
}

function largestCovering(coins, amountLovelace) {
  const ranked = [...coins].sort((left, right) => (right.lovelace ?? -1) - (left.lovelace ?? -1))
  const chosen = []
  let gathered = 0
  for (const coin of ranked) {
    if (gathered >= amountLovelace || chosen.length >= MAX_FUNDING_COINS) break
    chosen.push({ txHash: coin.txHash, outputIndex: coin.outputIndex })
    gathered += coin.lovelace ?? 0
  }
  return chosen
}

async function quietly(ask) {
  try {
    return (await ask()) || null
  } catch (e) {
    return null
  }
}

async function bech32Addresses(ask) {
  const found = (await quietly(ask)) ?? []
  return found.flatMap((hex) => {
    try {
      return [cip30AddressToBech32(addressBytesHex(hex))]
    } catch (e) {
      return []
    }
  })
}

export function paymentKeyHashOf(address) {
  try {
    const bytes = bech32.fromWords(bech32.decode(address, 1000).words)
    const kind = bytes[0] >> 4
    if (bytes.length < 29 || kind > 7 || kind % 2 !== 0) {
      return null
    }
    return bytesToHex(bytes.slice(1, 29))
  } catch (e) {
    return null
  }
}

export function availableWallets() {
  const cardano = typeof window !== 'undefined' && window.cardano ? window.cardano : {}
  return Object.keys(cardano)
    .filter((key) => {
      const wallet = cardano[key]
      return wallet && typeof wallet.enable === 'function' && wallet.apiVersion
    })
    .map((key) => {
      const wallet = cardano[key]
      let api = null
      return {
        id: key,
        label: wallet.name || key,
        icon: wallet.icon,
        async connect() {
          api = await wallet.enable()
          const networkId = await api.getNetworkId()
          const [address = null] = await bech32Addresses(async () => [await api.getChangeAddress()])
          const used = await bech32Addresses(() => api.getUsedAddresses())
          const unused = await bech32Addresses(() => api.getUnusedAddresses())
          const addresses = [...new Set([address, ...used, ...unused].filter(Boolean))]
          return { address, addresses, mainnet: networkId === 1 }
        },
        async coins(amountLovelace = FEE_AND_COLLATERAL_LOVELACE) {
          const offered = (await api.getUtxos(cborUnsigned(amountLovelace))) ?? []
          return largestCovering(offered.map(coinOf), amountLovelace)
        },
        async collateral() {
          const offered = (await quietly(() => api.getCollateral?.({ amount: cborUnsigned(FEE_AND_COLLATERAL_LOVELACE) }))) ?? []
          const collateral = offered.length ? offered : ((await quietly(() => api.experimental?.getCollateral?.())) ?? [])
          return collateral.slice(0, MAX_COLLATERAL_COINS).map(utxoReferenceOf)
        },
        async sign(unsignedCbor) {
          return await api.signTx(unsignedCbor, true)
        }
      }
    })
}
