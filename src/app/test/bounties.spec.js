import { describe, it, expect, vi, beforeEach } from 'vitest'
import axios from 'axios'
import { badgeMarkdown, badgeUrl, bountyRoute, checkWorkItem, contributionLabel, describeWorkItem, explorerAddressUrl, explorerUrl, fetchScript, formatAda, itemLabel, networkFor, payoutAddressProblem, payoutLine, prepareLock, prepareRefund, pullRequestLines, reasonFor, settlementFeeOwed, shortAddress, signAndSubmit, timeLeft, workItemIdOf } from '../src/bounties'
import { PAYEE } from './fixtures'

vi.mock('axios', () => ({
  default: { get: vi.fn(), post: vi.fn() }
}))

const MINUTE = 60_000
const HOUR = 60 * MINUTE
const DAY = 24 * HOUR
const NOW = 1_798_000_000_000

beforeEach(() => {
  axios.get.mockReset()
  axios.post.mockReset()
})

describe('the escrow api', () => {
  it('asks for the script of the network it is given', async () => {
    axios.get.mockResolvedValue({ data: { address: 'addr_test1x', scriptHash: 'abc' } })

    const script = await fetchScript('preprod')

    expect(axios.get).toHaveBeenCalledWith('/api/bounty/script', { params: { network: 'preprod' } })
    expect(script.scriptHash).toBe('abc')
  })

  it('returns the body of a prepare call', async () => {
    axios.post.mockResolvedValue({ data: { cborHex: '84a3' } })

    expect((await prepareLock({ network: 'preprod' })).cborHex).toBe('84a3')
    expect(axios.post).toHaveBeenCalledWith('/api/bounty/lock', { network: 'preprod' })
    await prepareRefund({ network: 'preprod' })
    expect(axios.post).toHaveBeenCalledWith('/api/bounty/refund', { network: 'preprod' })
  })

  it('signs with the wallet and sends the witness back for assembly', async () => {
    const adapter = { sign: vi.fn(() => Promise.resolve('a100818258')) }
    axios.post.mockResolvedValue({ data: { accepted: true, transactionId: 'tx1' } })

    const result = await signAndSubmit(adapter, 'preprod', '84a3')

    expect(adapter.sign).toHaveBeenCalledWith('84a3')
    expect(axios.post).toHaveBeenCalledWith('/api/bounty/submit', {
      network: 'preprod',
      preparedCborHex: '84a3',
      witnessHex: 'a100818258'
    })
    expect(result.transactionId).toBe('tx1')
  })

  it('asks docket, through escrow, about the issue a funder named', async () => {
    axios.get.mockResolvedValue({ data: { id: '917267905328938830', fundable: true } })

    const item = await describeWorkItem('https://github.com/trevorism/attest/issues/42')

    expect(axios.get).toHaveBeenCalledWith('/api/work/item', {
      params: { ref: 'https://github.com/trevorism/attest/issues/42' }
    })
    expect(item.fundable).toBe(true)
  })

  it('asks the oracle to check one item on the board network', async () => {
    axios.post.mockResolvedValue({ data: { published: [] } })

    await checkWorkItem('preprod', '917267905328938830')

    expect(axios.post).toHaveBeenCalledWith('/api/work/item/917267905328938830/check', null, {
      params: { network: 'preprod' }
    })
  })

  it('prefers the reason the service gave over the transport message', () => {
    expect(reasonFor({ message: 'Request failed', response: { data: { message: 'Deadline passed' } } })).toBe('Deadline passed')
    expect(reasonFor(new Error('Network Error'))).toBe('Network Error')
  })
})

describe('money and time', () => {
  it('shows ada without trailing zeros or lost precision', () => {
    expect(formatAda(50_000_000)).toBe('50')
    expect(formatAda(1_500_000)).toBe('1.5')
    expect(formatAda(1_234_567)).toBe('1.234567')
    expect(formatAda(1_000_000_000)).toBe('1,000')
  })

  it('computes the settlement fee exactly as the server does', () => {
    const fee = { feedPolicyId: 'pol', minimumLovelace: 1_000_000, costLovelace: 1_000_000, marginBasisPoints: 100 }

    expect(settlementFeeOwed(fee, 'pol', 50_000_000, 5_000_000)).toBe(1_500_000)
    expect(settlementFeeOwed({ ...fee, costLovelace: 0 }, 'pol', 5_000_000, 0)).toBe(1_000_000)
  })

  it('charges nothing for a bounty the oracle will not service', () => {
    const fee = { feedPolicyId: 'pol', minimumLovelace: 1_000_000, costLovelace: 600_000, marginBasisPoints: 100 }

    expect(settlementFeeOwed(fee, 'other', 50_000_000, 0)).toBe(0)
    expect(settlementFeeOwed(fee, 'pol', 4_000_000, 5_000_000)).toBe(0)
    expect(settlementFeeOwed(null, 'pol', 50_000_000, 0)).toBe(0)
  })

  it('says how long is left in the largest unit that reads naturally', () => {
    expect(timeLeft(NOW + 30 * MINUTE, NOW)).toBe('30 minutes left')
    expect(timeLeft(NOW + 20_000, NOW)).toBe('1 minute left')
    expect(timeLeft(NOW + 5 * HOUR, NOW)).toBe('5 hours left')
    expect(timeLeft(NOW + 47 * HOUR, NOW)).toBe('47 hours left')
    expect(timeLeft(NOW + 2 * DAY, NOW)).toBe('2 days left')
    expect(timeLeft(NOW + 30 * DAY + HOUR, NOW)).toBe('30 days left')
  })

  it('calls a bounty whose deadline has passed expired', () => {
    expect(timeLeft(NOW, NOW)).toBe('expired')
    expect(timeLeft(NOW - DAY, NOW)).toBe('expired')
  })
})

describe('work items and payout lines', () => {
  it('finds the docket item a work bounty pays for in its feed name', () => {
    expect(workItemIdOf({ feedName: 'work:917267905328938830' })).toBe('917267905328938830')
  })

  it('finds no item behind a suite bounty, a malformed feed, or no bounty at all', () => {
    expect(workItemIdOf({ feedName: 'testsuite:attest:cucumber' })).toBe(null)
    expect(workItemIdOf({ feedName: 'work:0917' })).toBe(null)
    expect(workItemIdOf({ feedName: 'work:12345678901234567890' })).toBe(null)
    expect(workItemIdOf(null)).toBe(null)
  })

  it('names items and pull requests the way GitHub writes them', () => {
    expect(itemLabel('github:trevorism/docket#5')).toBe('trevorism/docket#5')
    expect(contributionLabel('github:trevorism/docket/pull/4')).toBe('trevorism/docket#4')
  })

  it('writes the payout line in the shape the oracle reads', () => {
    expect(payoutLine(PAYEE)).toBe(`payout: ${PAYEE}`)
  })

  it('hands a solver both lines their pull request needs, so it closes the issue and names the payee', () => {
    expect(pullRequestLines({ ref: 'github:trevorism/docket#5' }, PAYEE).split('\n'))
      .toEqual(['Closes trevorism/docket#5', '', `payout: ${PAYEE}`])
  })

  it('accepts an address the oracle can pay on the board network', () => {
    expect(payoutAddressProblem(PAYEE, 'preprod')).toBe('')
    expect(payoutAddressProblem(`  ${PAYEE} `, 'preprod')).toBe('')
  })

  it('refuses an address the oracle would refuse, saying what is wrong', () => {
    const mainnet = 'addr1qx2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3n0d3vllmyqwsx5wktcd8cc3sq835lu7drv2xwl2wywfgse35a3x'
    const brokenChecksum = PAYEE.slice(0, -1) + (PAYEE.endsWith('c') ? 'q' : 'c')

    expect(payoutAddressProblem('', 'preprod')).toContain('Enter the Cardano address')
    expect(payoutAddressProblem(mainnet, 'preprod')).toBe('A preprod address starts with addr_test1')
    expect(payoutAddressProblem(PAYEE, 'mainnet')).toBe('A mainnet address starts with addr1')
    expect(payoutAddressProblem('addr_test1' + PAYEE.slice(10).toUpperCase(), 'preprod')).toContain('never contains')
    expect(payoutAddressProblem(brokenChecksum, 'preprod')).toContain('not a valid Cardano address')
    expect(payoutAddressProblem('stake_test1uzm5txe0mvatr3d3q5gwqepm9eqpcdwy3zl6dtk7sj3sy5gx4v2ld', 'preprod'))
      .toBe('A preprod address starts with addr_test1')
  })

  it('shortens an address only when there is something to hide', () => {
    expect(shortAddress(PAYEE)).toBe(`${PAYEE.slice(0, 14)}…${PAYEE.slice(-6)}`)
    expect(shortAddress('addr_test1short')).toBe('addr_test1short')
  })

  it('routes to a bounty by the output that holds it', () => {
    expect(bountyRoute({ utxo: { txHash: 'aa11', outputIndex: 2 } }))
      .toEqual({ name: 'bounty', params: { txHash: 'aa11', index: '2' } })
  })
})

describe('networks and explorers', () => {
  it('maps the wallet network id onto the name the api uses', () => {
    expect(networkFor(true)).toBe('mainnet')
    expect(networkFor(false)).toBe('preprod')
  })

  it('links to the explorer for the network', () => {
    expect(explorerUrl('preprod', 'abc')).toBe('https://preprod.cardanoscan.io/transaction/abc')
    expect(explorerUrl('mainnet', 'abc')).toBe('https://cardanoscan.io/transaction/abc')
    expect(explorerAddressUrl('preprod', 'addr_test1x')).toBe('https://preprod.cardanoscan.io/address/addr_test1x')
  })
})

describe('badgeMarkdown', () => {
  it('links a badge for the item back to the bounty page', () => {
    expect(badgeUrl('https://escrow.example', '42', 'preprod')).toBe('https://escrow.example/api/work/item/42/badge.svg?network=preprod')
    expect(badgeMarkdown('https://escrow.example', '42', 'preprod', 'https://escrow.example/#/bounty/aa/0')).toBe(
      '[![Cardano bounty](https://escrow.example/api/work/item/42/badge.svg?network=preprod)](https://escrow.example/#/bounty/aa/0)'
    )
  })
})
