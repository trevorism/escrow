export const PAYEE =
  'addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuq90y0vqkxpry20pkv2sd7rw26ezkde85jswcahr2k0zpdq3u2ehc'
export const PAYEE_KEY_HASH = '1752bc1f33e07550b9a92ca694669b28046ec0acc62d4ea75fff2bf0'
export const ITEM_ID = '917267905328938830'
export const DAY = 86_400_000
export const LOCK_TX = 'aa11'.padEnd(64, '0')

export function workItem(overrides = {}) {
  return {
    id: ITEM_ID,
    ref: 'github:trevorism/attest#42',
    tracker: 'github:trevorism/attest',
    title: 'Retry a refused claim',
    url: 'https://github.com/trevorism/attest/issues/42',
    state: 'open',
    optedOut: false,
    fundable: true,
    feedName: `work:${ITEM_ID}`,
    subjectHex: '393137323637393035333238393338383330',
    ...overrides
  }
}

export function bounty(overrides = {}) {
  return {
    utxo: { txHash: LOCK_TX, outputIndex: 0 },
    lovelace: 50_000_000,
    funderKeyHash: PAYEE_KEY_HASH,
    feedPolicyId: '1dc1',
    feedName: `work:${ITEM_ID}`,
    subjectHex: '393137323637393035333238393338383330',
    required: 'resolved',
    deadline: Date.now() + 12 * DAY,
    openedAt: Date.now() - DAY,
    expired: false,
    workItem: workItem(),
    ...overrides
  }
}
