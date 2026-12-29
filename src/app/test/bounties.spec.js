import { describe, it, expect, vi, beforeEach } from 'vitest'
import axios from 'axios'
import {
  fetchScript, prepareClaim, signAndSubmit, reasonFor, networkFor, explorerUrl, settlementFeeOwed, describeWorkItem,
  checkWorkItem, workItemIdOf, canonicalContribution, claimMessage, claimComment, utf8Hex
} from '../src/bounties'

vi.mock('axios', () => ({
  default: { get: vi.fn(), post: vi.fn() }
}))

beforeEach(() => {
  axios.get.mockReset()
  axios.post.mockReset()
})

describe('bounties', () => {
  it('asks for the script of the network it is given', async () => {
    axios.get.mockResolvedValue({ data: { address: 'addr_test1x', scriptHash: 'abc' } })

    const script = await fetchScript('preprod')

    expect(axios.get).toHaveBeenCalledWith('/api/bounty/script', { params: { network: 'preprod' } })
    expect(script.scriptHash).toBe('abc')
  })

  it('returns the body of a prepare call', async () => {
    axios.post.mockResolvedValue({ data: { cborHex: '84a3' } })

    expect((await prepareClaim({ network: 'preprod' })).cborHex).toBe('84a3')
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

  it('prefers the reason the service gave over the transport message', () => {
    const error = { response: { data: { message: 'This bounty expired' } }, message: 'Request failed' }

    expect(reasonFor(error)).toBe('This bounty expired')
  })

  it('falls back to the transport message when the service said nothing', () => {
    expect(reasonFor(new Error('Network Error'))).toBe('Network Error')
  })

  it('maps the wallet network id onto the name the api uses', () => {
    expect(networkFor(true)).toBe('mainnet')
    expect(networkFor(false)).toBe('preprod')
  })

  it('links to the explorer for the network the transaction was submitted to', () => {
    expect(explorerUrl('mainnet', 'tx1')).toBe('https://cardanoscan.io/transaction/tx1')
    expect(explorerUrl('preprod', 'tx1')).toBe('https://preprod.cardanoscan.io/transaction/tx1')
  })

  const FEE = {
    feedPolicyId: '1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f',
    costLovelace: 600000,
    marginBasisPoints: 100,
    minimumLovelace: 1000000
  }

  it('computes the settlement fee exactly as the server does', () => {
    expect(settlementFeeOwed(FEE, FEE.feedPolicyId, 50_000_000, 5_000_000)).toBe(1_100_000)
    expect(settlementFeeOwed(FEE, FEE.feedPolicyId, 1_000_000_000, 5_000_000)).toBe(10_600_000)
    expect(settlementFeeOwed(FEE, FEE.feedPolicyId, 5_000_000, 5_000_000)).toBe(1_000_000)
  })

  it('charges nothing for a bounty the platform will not service', () => {
    expect(settlementFeeOwed(FEE, 'aa'.repeat(28), 50_000_000, 5_000_000)).toBe(0)
    expect(settlementFeeOwed(FEE, FEE.feedPolicyId, 4_999_999, 5_000_000)).toBe(0)
    expect(settlementFeeOwed(null, FEE.feedPolicyId, 50_000_000, 5_000_000)).toBe(0)
    expect(settlementFeeOwed(FEE, '', 50_000_000, 5_000_000)).toBe(0)
  })
})

describe('work bounties', () => {
  it('asks docket, through escrow, about the issue a funder named', async () => {
    axios.get.mockResolvedValue({ data: { id: '917267905328938830', fundable: true } })

    const item = await describeWorkItem('https://github.com/trevorism/attest/issues/42')

    expect(axios.get).toHaveBeenCalledWith('/api/work/item', {
      params: { ref: 'https://github.com/trevorism/attest/issues/42' }
    })
    expect(item.fundable).toBe(true)
  })

  it('asks the oracle to check one item on the network the wallet is on', async () => {
    axios.post.mockResolvedValue({ data: { published: [] } })

    await checkWorkItem('preprod', '917267905328938830')

    expect(axios.post).toHaveBeenCalledWith('/api/work/item/917267905328938830/check', null, {
      params: { network: 'preprod' }
    })
  })

  it('finds the docket item a work bounty pays for in its feed name', () => {
    expect(workItemIdOf({ feedName: 'work:917267905328938830' })).toBe('917267905328938830')
  })

  it('finds no item behind a suite bounty, a malformed feed, or no bounty at all', () => {
    expect(workItemIdOf({ feedName: 'testsuite:attest:cucumber' })).toBe(null)
    expect(workItemIdOf({ feedName: 'work:0917' })).toBe(null)
    expect(workItemIdOf({ feedName: 'work:12345678901234567890' })).toBe(null)
    expect(workItemIdOf(null)).toBe(null)
  })

  it('names a pull request the way docket does, whatever link was pasted', () => {
    expect(canonicalContribution('https://github.com/Trevorism/Attest/pull/57')).toBe('github:trevorism/attest/pull/57')
    expect(canonicalContribution(' https://github.com/trevorism/attest/pull/57/files ')).toBe('github:trevorism/attest/pull/57')
    expect(canonicalContribution('https://github.com/trevorism/attest/pull/57#issuecomment-1')).toBe('github:trevorism/attest/pull/57')
    expect(canonicalContribution('GitHub:Trevorism/attest/pull/57')).toBe('github:trevorism/attest/pull/57')
  })

  it('refuses anything that is not a pull request, rather than signing a claim that can never match', () => {
    expect(() => canonicalContribution('https://github.com/trevorism/attest/issues/42')).toThrow('link to your pull request')
    expect(() => canonicalContribution('https://gitlab.com/trevorism/attest/pull/57')).toThrow('link to your pull request')
    expect(() => canonicalContribution('')).toThrow('link to your pull request')
  })

  it('signs a message that binds the claim to one network and one pull request', () => {
    expect(claimMessage('preprod', 'github:trevorism/attest/pull/57'))
      .toBe('trevorism-bounty-claim/v1 preprod github:trevorism/attest/pull/57')
  })

  it('writes the comment in the exact shape the oracle parses', () => {
    const comment = claimComment({
      contribution: 'github:trevorism/attest/pull/57',
      network: 'preprod',
      address: 'addr_test1payee',
      signature: '845846a201276761',
      key: 'a4010103272006'
    })

    expect(comment.split('\n')).toEqual([
      'trevorism-bounty-claim/v1',
      'contribution: github:trevorism/attest/pull/57',
      'network: preprod',
      'address: addr_test1payee',
      'signature: 845846a201276761',
      'key: a4010103272006'
    ])
  })

  it('hands the wallet the message as utf-8 bytes in hex', () => {
    expect(utf8Hex('v1 a')).toBe('76312061')
    expect(utf8Hex('€')).toBe('e282ac')
  })
})
