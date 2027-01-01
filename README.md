# escrow
![Build](https://github.com/trevorism/escrow/actions/workflows/deploy.yml/badge.svg)
![GitHub last commit](https://img.shields.io/github/last-commit/trevorism/escrow)
![GitHub language count](https://img.shields.io/github/languages/count/trevorism/escrow)
![GitHub top language](https://img.shields.io/github/languages/top/trevorism/escrow)

# What a bounty pays for

A bounty funds a public work item, such as a GitHub issue, and pays whoever's accepted contribution
resolves it. The solver names where to be paid with one line, `payout: addr1...`, in their pull request's
description or in a comment on it; once the pull request merges and closes the item, the oracle attests the
resolution and claims the reward on the solver's behalf. Nothing is signed and no account is needed. The
design is in [attest/WORK_BOUNTIES.md](https://github.com/trevorism/attest/blob/master/WORK_BOUNTIES.md).

# The board

The board at https://escrow.trade.trevorism.com gives each role one next step. A funder locks a reward on an
issue at `#/fund`, which needs a Trevorism login and a CIP-30 wallet. A solver opens the bounty's page,
`#/bounty/<transaction>`, which writes the lines to paste into their pull request and asks the oracle to check
on demand; they need neither. A funder takes an expired bounty back from the same page.

Locks and reclaims spend coins from anywhere in the connected wallet, not only its change address. The board
offers the largest coins first, up to 10, through `fundingUtxos`, and the change returns to the change address.
A lock request without `fundingUtxos` spends only what `funderAddress` holds.

A link to `#/fund?issue=<GitHub issue URL>&ada=<reward>&within=week|fortnight|month|quarter` opens the form
filled in.

Once a bounty is locked, the fund page and the bounty's page offer Markdown for a badge the funder can paste
into the issue. `GET /api/work/item/<id>/badge.svg?network=preprod` reads the chain and shows the ADA still
claimable on the item, or that its bounties expired or closed. It is served `no-cache`, so GitHub's image proxy
picks up changes, and one chain read serves every badge for a minute.

Bounties on a test suite are retired: `POST /api/bounty/lock` refuses a request that names no `workItem`.
Any already on chain still settle, and suite attestations stay as evidence for gates.

# Where bounties can be locked

escrow serves preprod and preview. Every request names its network, and `CardanoNetwork.ENABLED` lists the
ones it may name, so mainnet is refused until it is deliberately enabled in a reviewed change. A mainnet
wallet sees that refusal on the board.

Once mainnet is enabled, a bounty there can hold at most 100 ADA while the platform is new. The cap is set
per network in `escrow.max-bounty-lovelace`. The test networks have none, and the lock form warns before
anyone signs a reward over it.

# What a bounty trusts

A bounty's whole trust decision is the `feed_policy` written into its datum: that policy id
identifies one publisher, and the claim branch reads the attestation from a reference input
carrying a token of that policy.

A claim must pay the payee at least everything the bounty holds, tokens included, and one
transaction can spend only one bounty, whatever staking key its address carries. So a single payment
can never settle two bounties.

Two consequences are worth knowing before locking anything. The oracle names the payee, not the
funder — the datum constrains the feed, subject, required result, deadline and when the bounty
opened, and says nothing about who gets paid. And claiming requires no signature from anyone, so
whoever can see the published payload can build the claim, and the funds go to the payee regardless.

# What settles a bounty

Only an observation made at or after the moment the bounty was locked. The datum records that
moment as `opened_at`, and the validator accepts an attestation whose `observed_at` is no earlier.
Once such an attestation is on chain it stays claimable until the deadline, however long ago the
work resolved. A bounty asks for evidence gathered after it was offered, not for evidence that is fresh
at the moment of claiming.

The feed holds only its latest attestation, so a later run that publishes a different result
replaces the one that qualified. Claim promptly once a qualifying attestation appears.

The full account is in [attest/TRUST.md](https://github.com/trevorism/attest/blob/master/TRUST.md).

# How to build
`gradle clean build`
