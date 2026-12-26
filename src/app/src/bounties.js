import axios from 'axios'

export async function fetchScript(network) {
  const { data } = await axios.get('/api/bounty/script', { params: { network } })
  return data
}

export function prepareLock(request) {
  return post('/api/bounty/lock', request)
}

export function prepareClaim(request) {
  return post('/api/bounty/claim', request)
}

export function prepareRefund(request) {
  return post('/api/bounty/refund', request)
}

export function submit(request) {
  return post('/api/bounty/submit', request)
}

// The wallet signs the body we prepared and returns a witness set; the service puts the two back
// together and broadcasts, so the browser never has to touch CBOR.
export async function signAndSubmit(adapter, network, preparedCborHex) {
  const witnessHex = await adapter.sign(preparedCborHex)
  return await submit({ network, preparedCborHex, witnessHex })
}

async function post(path, request) {
  const { data } = await axios.post(path, request)
  return data
}

// Our handlers answer with { message }; anything else is a transport failure and keeps its own text.
export function reasonFor(error) {
  return error?.response?.data?.message || error?.message || String(error)
}

export function networkFor(mainnet) {
  return mainnet ? 'mainnet' : 'preprod'
}

export function explorerUrl(network, transactionId) {
  const host = network === 'mainnet' ? 'cardanoscan.io' : `${network}.cardanoscan.io`
  return `https://${host}/transaction/${transactionId}`
}
