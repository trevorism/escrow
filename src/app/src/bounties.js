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

export const CLAIM_VERSION = 'trevorism-bounty-claim/v1'
export const WORK_FEED_PREFIX = 'work:'

const GITHUB_PULL_URL =
  /^https:\/\/github\.com\/([A-Za-z0-9][A-Za-z0-9-]{0,38})\/([A-Za-z0-9._-]{1,100})\/pull\/([1-9][0-9]{0,8})(?:[/?#].*)?$/
const GITHUB_PULL_REF = /^github:([A-Za-z0-9][A-Za-z0-9-]{0,38})\/([A-Za-z0-9._-]{1,100})\/pull\/([1-9][0-9]{0,8})$/i
const WORK_FEED = /^work:([1-9][0-9]{0,18})$/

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

export function workItemIdOf(bounty) {
  const match = WORK_FEED.exec(bounty?.feedName ?? '')
  return match ? match[1] : null
}

export function canonicalContribution(text) {
  const trimmed = (text ?? '').trim()
  const match = trimmed.match(GITHUB_PULL_URL) ?? trimmed.match(GITHUB_PULL_REF)
  if (!match) {
    throw new Error('Paste the link to your pull request, such as https://github.com/owner/repo/pull/57')
  }
  return `github:${match[1].toLowerCase()}/${match[2].toLowerCase()}/pull/${match[3]}`
}

export function claimMessage(network, contribution) {
  return `${CLAIM_VERSION} ${network} ${contribution}`
}

export function claimComment({ contribution, network, address, signature, key }) {
  return [
    CLAIM_VERSION,
    `contribution: ${contribution}`,
    `network: ${network}`,
    `address: ${address}`,
    `signature: ${signature}`,
    `key: ${key}`
  ].join('\n')
}

export function utf8Hex(text) {
  return Array.from(new TextEncoder().encode(text))
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('')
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
