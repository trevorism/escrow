import { describe, it, expect, vi, beforeEach } from 'vitest'
import axios from 'axios'
import { fetchScript, prepareClaim, signAndSubmit, reasonFor, networkFor, explorerUrl } from '../src/bounties'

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
})
