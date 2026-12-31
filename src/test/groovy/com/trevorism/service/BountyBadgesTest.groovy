package com.trevorism.service

import com.trevorism.model.OpenBounty
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyBadgesTest {

    static final String ITEM = "4579723688452370787"
    static final long NOW = 1798740000000L
    static final long DAY = 86_400_000L

    static class ScriptedBounties extends BountyService {
        List<OpenBounty> locked = []
        RuntimeException failure
        List<String> reads = []

        ScriptedBounties() {
            super(null, null, null, null, null, null, null)
        }

        @Override
        List<OpenBounty> lockedAt(String networkName) {
            reads << networkName
            if (failure) {
                throw failure
            }
            return locked
        }
    }

    static class ClockedBadges extends BountyBadges {
        long clock = NOW

        ClockedBadges(BountyService bounties) {
            super(bounties)
        }

        @Override
        protected long now() {
            return clock
        }
    }

    static OpenBounty bounty(Map overrides = [:]) {
        OpenBounty bounty = new OpenBounty(utxo: new UtxoReference(txHash: "aa".repeat(32), outputIndex: 0),
                lovelace: 50_000_000G, feedName: "work:${ITEM}".toString(), required: "resolved", deadline: NOW + DAY)
        overrides.each { Object field, Object value -> bounty[(String) field] = value }
        return bounty
    }

    ScriptedBounties chain = new ScriptedBounties()
    ClockedBadges badges = new ClockedBadges(chain)

    @Test
    void aClaimableBountyShowsItsRewardInGreen() {
        chain.locked = [bounty()]

        String svg = badges.badgeFor(ITEM, "preprod")

        assertTrue(svg.contains('aria-label="bounty: 50 ADA"'), svg)
        assertTrue(svg.contains(BountyBadges.CLAIMABLE_COLOR), svg)
        assertEquals(["preprod"], chain.reads)
    }

    @Test
    void severalBountiesOnTheItemAreAddedUpAndOthersIgnored() {
        chain.locked = [bounty(), bounty(lovelace: 1_500_000G), bounty(feedName: "work:1", lovelace: 900_000_000G),
                        bounty(lovelace: 7_000_000G, deadline: NOW - 1)]

        assertTrue(badges.badgeFor(ITEM, "preprod").contains('aria-label="bounty: 51.5 ADA"'))
    }

    @Test
    void bountiesPastTheirDeadlineReadAsExpired() {
        chain.locked = [bounty(deadline: NOW)]

        String svg = badges.badgeFor(ITEM, "preprod")

        assertTrue(svg.contains('aria-label="bounty: expired"'), svg)
        assertTrue(svg.contains(BountyBadges.QUIET_COLOR), svg)
    }

    @Test
    void anItemWithNothingLockedReadsAsClosed() {
        assertTrue(badges.badgeFor(ITEM, "preprod").contains('aria-label="bounty: closed"'))
    }

    @Test
    void oneChainReadServesEveryBadgeForAMinute() {
        chain.locked = [bounty()]
        badges.badgeFor(ITEM, "preprod")
        badges.badgeFor("1", "preprod")
        badges.clock = NOW + BountyBadges.SNAPSHOT_MILLIS - 1
        badges.badgeFor(ITEM, "preprod")

        assertEquals(1, chain.reads.size())

        chain.locked = []
        badges.clock = NOW + BountyBadges.SNAPSHOT_MILLIS
        assertTrue(badges.badgeFor(ITEM, "preprod").contains('aria-label="bounty: closed"'))
        assertEquals(2, chain.reads.size())
    }

    @Test
    void aBountyExpiresOnTheBadgeEvenBetweenChainReads() {
        chain.locked = [bounty(deadline: NOW + 1000)]
        badges.badgeFor(ITEM, "preprod")

        badges.clock = NOW + 1000

        assertTrue(badges.badgeFor(ITEM, "preprod").contains('aria-label="bounty: expired"'))
    }

    @Test
    void aChainThatCannotBeReadShowsAsUnavailable() {
        chain.failure = new IllegalStateException("Koios answered 503")

        assertTrue(badges.badgeFor(ITEM, "preprod").contains('aria-label="bounty: unavailable"'))
    }

    @Test
    void somethingThatIsNotAnItemIdOrNetworkIsABadRequest() {
        assertThrows(IllegalArgumentException) { badges.badgeFor("not-an-id", "preprod") }
        chain.failure = new IllegalArgumentException("Unknown network: moon")
        assertThrows(IllegalArgumentException) { badges.badgeFor(ITEM, "moon") }
        assertTrue(chain.reads == ["moon"])
    }
}
