import { bech32 } from 'bech32'

function hexToBytes(hex) {
  const clean = hex.startsWith('0x') ? hex.slice(2) : hex
  const out = new Uint8Array(clean.length / 2)
  for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.substr(i * 2, 2), 16)
  return out
}

// CIP-30 hands back addresses as hex, sometimes still wrapped in a CBOR bytestring header. The API
// wants bech32, and the header's low nibble says which network the address belongs to.
export function cip30AddressToBech32(hex) {
  let bytes = hexToBytes(hex)
  if (bytes.length > 2 && bytes[0] === 0x58) bytes = bytes.slice(2)
  const prefix = (bytes[0] & 0x0f) === 0x01 ? 'addr' : 'addr_test'
  return bech32.encode(prefix, bech32.toWords(bytes), 1000)
}

// Every CIP-30 wallet injects itself into window.cardano, so discovery is generic: Lace, Eternl,
// Nami, Typhon, Yoroi and anything else following the standard show up without being named here.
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
            address = cip30AddressToBech32(await api.getChangeAddress())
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
