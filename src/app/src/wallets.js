import { bech32 } from 'bech32'

function hexToBytes(hex) {
  const clean = hex.startsWith('0x') ? hex.slice(2) : hex
  const out = new Uint8Array(clean.length / 2)
  for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.substr(i * 2, 2), 16)
  return out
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
      let changeAddressHex = null
      return {
        id: key,
        label: wallet.name || key,
        icon: wallet.icon,
        async connect() {
          api = await wallet.enable()
          const networkId = await api.getNetworkId()
          let address = null
          try {
            changeAddressHex = addressBytesHex(await api.getChangeAddress())
            address = cip30AddressToBech32(changeAddressHex)
          } catch (e) {
            address = null
          }
          return { address, mainnet: networkId === 1 }
        },
        async sign(unsignedCbor) {
          return await api.signTx(unsignedCbor, true)
        },
        async signData(payloadHex) {
          if (typeof api?.signData !== 'function' || !changeAddressHex) {
            throw new Error('This wallet cannot sign a message with the address it shared')
          }
          return await api.signData(changeAddressHex, payloadHex)
        }
      }
    })
}
