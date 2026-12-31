import axios from 'axios'
import { bech32 } from 'bech32'

const WORK_FEED = /^work:([1-9][0-9]{0,18})$/
const PAYABLE_ADDRESS = /^addr(?:_test)?1[02-9ac-hj-np-z]+$/
const MINUTE = 60_000
const HOUR = 60 * MINUTE
const DAY = 24 * HOUR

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

export async function describeWorkItem(ref) {
  const { data } = await axios.get('/api/work/item', { params: { ref } })
  return data
}

export async function fetchWorkResolution(itemId) {
  const { data } = await axios.get(`/api/work/item/${itemId}/resolution`)
  return data
}

export async function checkWorkItem(network, itemId) {
  const { data } = await axios.post(`/api/work/item/${itemId}/check`, null, { params: { network } })
  return data
}

export function prepareLock(request) {
  return post('/api/bounty/lock', request)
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

export function adaOf(lovelace) {
  return Number(lovelace ?? 0) / 1_000_000
}

export function formatAda(lovelace) {
  return adaOf(lovelace).toLocaleString('en-US', { maximumFractionDigits: 6 })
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

export function workItemIdOf(bounty) {
  const match = WORK_FEED.exec(bounty?.feedName ?? '')
  return match ? match[1] : null
}

export function itemLabel(ref) {
  return (ref ?? '').replace(/^github:/i, '')
}

export function contributionLabel(ref) {
  return itemLabel(ref).replace('/pull/', '#')
}

export function payoutLine(address) {
  return `payout: ${address}`
}

export function pullRequestLines(item, address) {
  return [`Closes ${itemLabel(item?.ref)}`, '', payoutLine(address)].join('\n')
}

export function payoutAddressProblem(address, network) {
  const candidate = (address ?? '').trim()
  if (!candidate) {
    return 'Enter the Cardano address you want to be paid at'
  }
  const prefix = network === 'mainnet' ? 'addr1' : 'addr_test1'
  if (!candidate.startsWith(prefix)) {
    return `A ${network} address starts with ${prefix}`
  }
  if (!PAYABLE_ADDRESS.test(candidate)) {
    return 'That address has characters a Cardano address never contains; copy it from your wallet'
  }
  try {
    bech32.decode(candidate, 1000)
  } catch (e) {
    return 'That is not a valid Cardano address; check for a missing or mistyped character'
  }
  return ''
}

export function timeLeft(deadline, now) {
  const millis = Number(deadline) - now
  if (millis <= 0) {
    return 'expired'
  }
  if (millis < HOUR) {
    return plural(Math.max(1, Math.floor(millis / MINUTE)), 'minute') + ' left'
  }
  if (millis < 2 * DAY) {
    return plural(Math.floor(millis / HOUR), 'hour') + ' left'
  }
  return plural(Math.floor(millis / DAY), 'day') + ' left'
}

function plural(count, unit) {
  return `${count} ${unit}${count === 1 ? '' : 's'}`
}

export function dateOf(millis) {
  return new Date(Number(millis)).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}

export function shortAddress(address) {
  return address && address.length > 24 ? `${address.slice(0, 14)}…${address.slice(-6)}` : address
}

export function bountyRoute(bounty) {
  return { name: 'bounty', params: { txHash: bounty.utxo.txHash, index: String(bounty.utxo.outputIndex) } }
}

export function reasonFor(error) {
  return error?.response?.data?.message || error?.message || String(error)
}

export function networkFor(mainnet) {
  return mainnet ? 'mainnet' : 'preprod'
}

function explorerHost(network) {
  return network === 'mainnet' ? 'cardanoscan.io' : `${network}.cardanoscan.io`
}

export function explorerUrl(network, transactionId) {
  return `https://${explorerHost(network)}/transaction/${transactionId}`
}

export function explorerAddressUrl(network, address) {
  return `https://${explorerHost(network)}/address/${address}`
}

export function badgeUrl(origin, itemId, network) {
  return `${origin}/api/work/item/${itemId}/badge.svg?network=${encodeURIComponent(network)}`
}

export function badgeMarkdown(origin, itemId, network, pageUrl) {
  return `[![Cardano bounty](${badgeUrl(origin, itemId, network)})](${pageUrl})`
}
