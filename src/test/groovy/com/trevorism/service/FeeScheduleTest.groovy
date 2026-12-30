package com.trevorism.service

import com.trevorism.model.FeeOwed
import com.trevorism.model.FeedDirectory
import com.trevorism.model.SettlementFee
import org.junit.jupiter.api.Test

import static com.trevorism.service.OracleDirectoryTest.KEY_HASH
import static com.trevorism.service.OracleDirectoryTest.ONE_FEED
import static com.trevorism.service.OracleDirectoryTest.POLICY
import static com.trevorism.service.OracleDirectoryTest.StubDirectory
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue

class FeeScheduleTest {

    static final String PLATFORM_ADDRESS =
            "addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuq90y0vqkxpry20pkv2sd7rw26ezkde85jswcahr2k0zpdq3u2ehc"
    static final String SOMEONE_ELSE =
            "addr_test1qr9lzxr6amv5ll2wqn7nt2y7spgy0ju70cf85m3pd6cezrrg40525m97e4934s7jhlssyz54pdpcsarxt0cy3t66h67s3xy4cv"
    static final String OTHER_POLICY = "78d168b729df3ef1d3151cf9ac534e8c5ac9e4cbfc11e9d3d131e0af"

    static String publisher(String address = PLATFORM_ADDRESS) {
        return """{"configured":true,"network":"preprod","keyHash":"${KEY_HASH}","address":"${address}",
            "minBountyLovelace":5000000}"""
    }

    static FeeSchedule schedule(Map options = [:]) {
        String identity = options.containsKey("publisher") ? (String) options.publisher : publisher()
        String feeds = options.containsKey("feeds") ? (String) options.feeds : ONE_FEED
        String networks = options.containsKey("networks") ? (String) options.networks : "preprod"
        BountyLimits limits = options.containsKey("limits") ? (BountyLimits) options.limits : BountyLimits.NONE
        StubDirectory directory = new StubDirectory(["/api/oracle/publisher": identity,
                                                     "/api/oracle/script": OracleDirectoryTest.SCRIPT,
                                                     "/api/oracle/feeds": feeds])
        return new FeeSchedule(directory, new SettlementFeeTerms(networks, 600_000L, 100L, 1_000_000L), limits)
    }

    static BigInteger ada(long whole) {
        return BigInteger.valueOf(whole * 1_000_000L)
    }

    @Test
    void theFeeIsTheCostOfSettlingPlusOnePercentOfTheReward() {
        SettlementFee fee = new SettlementFee(costLovelace: 600_000L, marginBasisPoints: 100L, minimumLovelace: 1_000_000L)

        assertEquals(BigInteger.valueOf(1_100_000L), fee.forReward(ada(50)))
        assertEquals(BigInteger.valueOf(10_600_000L), fee.forReward(ada(1000)))
    }

    @Test
    void aSmallRewardStillPaysTheMinimumBecauseASmallerOutputWouldBeRejected() {
        SettlementFee fee = new SettlementFee(costLovelace: 600_000L, marginBasisPoints: 100L, minimumLovelace: 1_000_000L)

        assertEquals(BigInteger.valueOf(1_000_000L), fee.forReward(ada(5)))
    }

    @Test
    void theDirectoryTellsAFunderTheFeeBeforeTheyLock() {
        FeedDirectory listed = schedule().directoryOn("preprod")

        assertEquals(PLATFORM_ADDRESS, listed.settlementFee.address)
        assertEquals(POLICY, listed.settlementFee.feedPolicyId)
        assertEquals(600_000L, listed.settlementFee.costLovelace)
        assertEquals(100L, listed.settlementFee.marginBasisPoints)
    }

    @Test
    void aNetworkTheFeeIsNotChargedOnOffersNoFee() {
        assertNull(schedule(networks: "").directoryOn("preprod").settlementFee)
    }

    @Test
    void anOracleThatCannotBeAskedChargesNothingRatherThanGuessingWhereToSendIt() {
        StubDirectory unreachable = new StubDirectory([:])
        FeeSchedule fees = new FeeSchedule(unreachable, new SettlementFeeTerms("preprod", 600_000L, 100L, 1_000_000L), BountyLimits.NONE)

        assertNull(fees.directoryOn("preprod").settlementFee)
        assertNull(fees.owedFor("preprod", POLICY, ada(50)))
    }

    @Test
    void anOracleWithNoOpenFeedsStillChargesBecauseAWorkBountysFeedOpensWithItsFirstAttestation() {
        SettlementFee fee = schedule(feeds: "[]").directoryOn("preprod").settlementFee

        assertEquals(OracleDirectoryTest.POLICY, fee.feedPolicyId)
        assertEquals(PLATFORM_ADDRESS, fee.address)
    }

    @Test
    void anOracleNamingAnAddressThatIsNotItsOwnKeyGetsNoFeeSentThere() {
        FeeSchedule fees = schedule(publisher: publisher(SOMEONE_ELSE))

        assertNull(fees.directoryOn("preprod").settlementFee)
        assertNull(fees.owedFor("preprod", POLICY, ada(50)))
    }

    @Test
    void aBountyOnTheServicedFeedOwesTheFeeToTheOracle() {
        FeeOwed owed = schedule().owedFor("preprod", POLICY, ada(50))

        assertEquals(PLATFORM_ADDRESS, owed.address)
        assertEquals(BigInteger.valueOf(1_100_000L), owed.lovelace)
    }

    @Test
    void aBountyTrustingAnotherPublisherOwesThisPlatformNothing() {
        assertNull(schedule().owedFor("preprod", OTHER_POLICY, ada(50)))
    }

    @Test
    void aBountyUnderTheOraclesFloorIsNotServicedSoIsNotCharged() {
        assertNull(schedule().owedFor("preprod", POLICY, ada(5) - BigInteger.ONE))
        assertEquals(BigInteger.valueOf(1_000_000L), schedule().owedFor("preprod", POLICY, ada(5)).lovelace)
    }

    @Test
    void anAddressBelongsToAKeyOnlyWhenItsPaymentCredentialIsThatKey() {
        assertTrue(FeeSchedule.belongsTo(PLATFORM_ADDRESS, KEY_HASH, "preprod"))
        assertFalse(FeeSchedule.belongsTo(SOMEONE_ELSE, KEY_HASH, "preprod"))
        assertFalse(FeeSchedule.belongsTo(PLATFORM_ADDRESS, KEY_HASH, "mainnet"))
        assertFalse(FeeSchedule.belongsTo("not an address", KEY_HASH, "preprod"))
        assertFalse(FeeSchedule.belongsTo(null, KEY_HASH, "preprod"))
    }

    @Test
    void theDirectoryNamesTheCapSoTheFormCanWarnBeforeAnyoneSigns() {
        FeedDirectory listed = schedule(limits: new BountyLimits(0L, 25_000_000L, 0L)).directoryOn("preprod")

        assertEquals(25_000_000L, listed.maxBountyLovelace)
    }

    @Test
    void noCapIsReportedAsZero() {
        assertEquals(0L, schedule().directoryOn("preprod").maxBountyLovelace)
    }
}
