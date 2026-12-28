import axios from 'axios'

export async function fetchScript(network) {
  const { data } = await axios.get('/api/bounty/script', { params: { network } })
  return data
}

export async function fetchOpenBounties(network) {
  const { data } = await axios.get('/api/bounty', { params: { network } })
  return data
}

export async function fetchFeeds(network) {
  const { data } = await axios.get('/api/bounty/feeds', { params: { network } })
  return data
}

export function adaOf(lovelace) {
  return Number(lovelace ?? 0) / 1_000_000
}

export function settlementFeeOwed(fee, feedPolicyId, rewardLovelace, minBountyLovelace) {
  if (!fee || !feedPolicyId || feedPolicyId !== fee.feedPolicyId) {
    return 0
  }
  if (rewardLovelace < Number(minBountyLovelace ?? 0)) {
    return 0
  }
  const margin = Math.floor((rewardLovelace * Number(fee.marginBasisPoints)) / 10_000)
  return Math.max(Number(fee.minimumLovelace), Number(fee.costLovelace) + margin)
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

export async function signAndSubmit(adapter, network, preparedCborHex) {
  const witnessHex = await adapter.sign(preparedCborHex)
  return await submit({ network, preparedCborHex, witnessHex })
}

async function post(path, request) {
  const { data } = await axios.post(path, request)
  return data
}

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
