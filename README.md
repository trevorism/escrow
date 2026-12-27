# escrow
![Build](https://github.com/trevorism/escrow/actions/workflows/deploy.yml/badge.svg)
![GitHub last commit](https://img.shields.io/github/last-commit/trevorism/escrow)
![GitHub language count](https://img.shields.io/github/languages/count/trevorism/escrow)
![GitHub top language](https://img.shields.io/github/languages/top/trevorism/escrow)

# What a bounty trusts

A bounty's whole trust decision is the `feed_policy` written into its datum: that policy id
identifies one publisher, and the claim branch reads the attestation from a reference input
carrying a token of that policy.

Two consequences are worth knowing before locking anything. The oracle names the payee, not the
funder — the datum constrains the feed, subject, required result, deadline and staleness, and says
nothing about who gets paid. And claiming requires no signature from anyone, so whoever can see
the published payload can build the claim, and the funds go to the payee regardless.

The full account is in [attest/TRUST.md](https://github.com/trevorism/attest/blob/master/TRUST.md).

# How to build
`gradle clean build`
