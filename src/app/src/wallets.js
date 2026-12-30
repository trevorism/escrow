import { bech32 } from 'bech32'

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
          let address = null
          try {
            address = cip30AddressToBech32(addressBytesHex(await api.getChangeAddress()))
          } catch (e) {
            address = null
          }
          return { address, mainnet: networkId === 1 }
        },
        async sign(unsignedCbor) {
          return await api.signTx(unsignedCbor, true)
        }
      }
    })
}
