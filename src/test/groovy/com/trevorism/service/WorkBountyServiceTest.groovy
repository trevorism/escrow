package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Utxo
import com.trevorism.contract.BountyDatum
import com.trevorism.model.FeeOwed
import com.trevorism.model.FeedDirectory
import com.trevorism.model.LockRequest
import com.trevorism.model.OpenBounty
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.WorkItem
import org.junit.jupiter.api.Test

import static com.trevorism.service.BountyServiceTest.FUNDER
import static com.trevorism.service.BountyServiceTest.FUNDER_KEY_HASH
import static com.trevorism.service.BountyServiceTest.HOUR
import static com.trevorism.service.BountyServiceTest.NOW
import static com.trevorism.service.BountyServiceTest.STRANGER
import static com.trevorism.service.BountyServiceTest.FixedClockService
import static com.trevorism.service.BountyServiceTest.RecordingBuilder
import static com.trevorism.service.BountyServiceTest.StubAttestations
import static com.trevorism.service.BountyServiceTest.StubFeeSchedule
import static com.trevorism.service.BountyServiceTest.StubResolver
import static com.trevorism.service.BountyServiceTest.bountyUtxo
import static com.trevorism.service.BountyServiceTest.datum
import static com.trevorism.service.BountyServiceTest.plainUtxo
import static com.trevorism.service.BountyServiceTest.reference
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class WorkBountyServiceTest {

    static final String ITEM_ID = "917267905328938830"
    static final String ORACLE_POLICY = "1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f"

    static class StubDocket extends DocketClient {
        WorkItem answer
        RuntimeException failure
        List<String> registered = []
        List<String> looked = []

        StubDocket(WorkItem answer = openItem()) {
            super("https://docket.invalid", null)
            this.answer = answer
        }

        @Override
        WorkItem register(String ref) {
            registered << ref
            if (failure) {
                throw failure
            }
            return answer
        }

        @Override
        WorkItem registered(String id) {
            looked << id
            if (failure) {
                throw failure
            }
            return answer
        }
    }

    static class DirectoryFees extends StubFeeSchedule {
        String feedPolicyId

        DirectoryFees(String feedPolicyId = ORACLE_POLICY) {
            this.feedPolicyId = feedPolicyId
        }

        @Override
        FeedDirectory directoryOn(String networkName) {
            return new FeedDirectory(network: networkName, feedPolicyId: feedPolicyId)
        }
    }

    static WorkItem openItem(Map overrides = [:]) {
        WorkItem item = new WorkItem(id: ITEM_ID, ref: "github:trevorism/attest#42", tracker: "github:trevorism/attest",
                title: "Deploys flake", url: "https://github.com/trevorism/attest/issues/42", state: "open")
        overrides.each { Object field, Object value -> item[(String) field] = value }
        return item
    }

    static LockRequest workLock(Map overrides = [:]) {
        LockRequest request = new LockRequest(network: "preprod", funderAddress: FUNDER, ada: 50.0,
                deadline: System.currentTimeMillis() + HOUR, workItem: "https://github.com/trevorism/attest/issues/42")
        overrides.each { Object field, Object value -> request[(String) field] = value }
        return request
    }

    RecordingBuilder builder = new RecordingBuilder()
    StubDocket docket = new StubDocket()
    DirectoryFees fees = new DirectoryFees()

    BountyLimits limits = BountyLimits.NONE

    BountyService service(StubResolver resolver = new StubResolver()) {
        return new FixedClockService(builder, resolver, new StubAttestations(), fees, docket, limits)
    }

    @Test
    void aWorkItemIsPutOnTheDocketAndTheBountyLocksAgainstItsOwnFeed() {
        service().prepareLock(workLock())

        assertEquals(["https://github.com/trevorism/attest/issues/42"], docket.registered)
        BountyDatum locked = builder.locked
        assertEquals("work:${ITEM_ID}".toString(), locked.feedName)
        assertEquals("393137323637393035333238393338383330", locked.subjectHex)
        assertEquals("resolved", locked.required)
        assertEquals(ORACLE_POLICY, locked.feedPolicyId)
    }

    @Test
    void theSettlementFeeIsAskedForOnTheOraclesOwnPolicy() {
        service().prepareLock(workLock())

        assertEquals(["preprod", ORACLE_POLICY, BigInteger.valueOf(50_000_000L)], fees.asked[0])
    }

    @Test
    void lockDerivesTheFunderKeyHashFromTheFunderAddress() {
        UnsignedTransaction unsigned = service().prepareLock(workLock())

        assertEquals("lockcbor", unsigned.cborHex)
        assertEquals("CARDANO_CBOR", unsigned.signingFormat)
        assertEquals(FUNDER_KEY_HASH, builder.locked.funderKeyHash)
    }

    @Test
    void aLockCarriesTheSettlementFeeTheScheduleAsksFor() {
        FeeOwed owed = new FeeOwed(address: STRANGER, lovelace: BigInteger.valueOf(1_100_000L))
        fees.owed = owed

        service().prepareLock(workLock())

        assertEquals(owed, builder.lockFee)
    }

    @Test
    void aLockTheScheduleDoesNotChargeForCarriesNoFee() {
        service().prepareLock(workLock())

        assertNull(builder.lockFee)
    }

    @Test
    void lockStampsTheBountyWithTheMomentItOpenedSoOnlyLaterEvidenceCanSettleIt() {
        service().prepareLock(workLock())

        assertEquals(NOW, builder.locked.openedAt)
    }

    @Test
    void aDeadlineThatHasAlreadyPassedIsRefusedBeforeAnythingIsPutOnTheDocket() {
        assertThrows(IllegalArgumentException) { service().prepareLock(workLock(deadline: System.currentTimeMillis() - HOUR)) }
        assertTrue(docket.registered.isEmpty())
    }

    @Test
    void aNetworkThatIsNotEnabledIsRefusedBeforeAnythingIsPutOnTheDocket() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service().prepareLock(workLock(network: "mainnet"))
        }

        assertTrue(thrown.message.contains("mainnet is not enabled here yet"), thrown.message)
        assertTrue(docket.registered.isEmpty())
    }

    @Test
    void docketsRefusalIsTheFundersAnswer() {
        docket.failure = new IllegalArgumentException("github:trevorism/attest#42 is already closed, so a bounty locked now could never pay")

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { service().prepareLock(workLock()) }
        assertTrue(thrown.message.contains("already closed"), thrown.message)
        assertNull(builder.locked)
    }

    @Test
    void anItemThatCannotBeFundedIsRefusedEvenIfDocketHandedItBack() {
        docket.answer = openItem(optedOut: true, optedOutBecause: "the issue is labelled no-bounty")

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { service().prepareLock(workLock()) }
        assertTrue(thrown.message.contains("labelled no-bounty"), thrown.message)
        assertNull(builder.locked)
    }

    @Test
    void withoutTheOraclesFeedPolicyAWorkBountyCannotNameItsFeed() {
        fees.feedPolicyId = null

        assertThrows(IllegalStateException) { service().prepareLock(workLock()) }
        assertNull(builder.locked)
    }

    @Test
    void aRewardOverTheNetworksCapIsRefusedBeforeAnythingIsPutOnTheDocket() {
        limits = new BountyLimits(0L, 25_000_000L, 0L)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service().prepareLock(workLock(ada: 25.000001))
        }

        assertEquals("A bounty on preprod can hold at most 25 ADA while the platform is new; lock 25 ADA or less",
                thrown.message)
        assertTrue(docket.registered.isEmpty())
        assertNull(builder.locked)
    }

    @Test
    void aRewardAtTheCapIsLocked() {
        limits = new BountyLimits(0L, 25_000_000L, 0L)

        service().prepareLock(workLock(ada: 25.0))

        assertEquals("work:${ITEM_ID}".toString(), builder.locked.feedName)
    }

    @Test
    void aCapOnOneNetworkLeavesTheOthersAlone() {
        limits = new BountyLimits(100_000_000L, 0L, 0L)

        service().prepareLock(workLock(ada: 5000.0))

        assertEquals("work:${ITEM_ID}".toString(), builder.locked.feedName)
    }

    @Test
    void aLockSpendsTheCoinsTheWalletOffers() {
        StubResolver resolver = new StubResolver(known: [("e1".repeat(32)): plainUtxo("e1".repeat(32)),
                                                         ("e2".repeat(32)): plainUtxo("e2".repeat(32))])

        service(resolver).prepareLock(workLock(fundingUtxos: [reference("e1".repeat(32)), reference("e2".repeat(32))]))

        assertEquals(["e1".repeat(32), "e2".repeat(32)], builder.lockFunding*.txHash)
    }

    @Test
    void aLockWithoutCoinsLeavesTheBuilderToDrawOnTheFunderAddress() {
        service().prepareLock(workLock())

        assertEquals([], builder.lockFunding)
    }

    @Test
    void tooManyCoinsForALockAreRefusedBeforeAnythingIsPutOnTheDocket() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service().prepareLock(workLock(fundingUtxos: (1..11).collect { reference(Integer.toHexString(it).padLeft(64, '0')) }))
        }

        assertTrue(thrown.message.contains("A lock takes at most 10 funding"), thrown.message)
        assertTrue(docket.registered.isEmpty())
    }

    @Test
    void coinsTheWalletOfferedThatAreSpentOrNotOnChainAreLeftOut() {
        StubResolver resolver = new StubResolver(known: [("e1".repeat(32)): plainUtxo("e1".repeat(32)),
                                                         ("e3".repeat(32)): plainUtxo("e3".repeat(32))],
                spent: ["e1".repeat(32)] as Set)

        service(resolver).prepareLock(workLock(fundingUtxos: ["e1", "e2", "e3"].collect { reference(it.repeat(32)) }))

        assertEquals(["e3".repeat(32)], builder.lockFunding*.txHash)
    }

    @Test
    void whenNoOfferedCoinIsLiveTheLockDrawsOnTheFunderAddress() {
        StubResolver resolver = new StubResolver(known: [("e1".repeat(32)): plainUtxo("e1".repeat(32))], spent: ["e1".repeat(32)] as Set)

        service(resolver).prepareLock(workLock(fundingUtxos: [reference("e1".repeat(32))]))

        assertEquals([], builder.lockFunding)
    }

    @Test
    void theCoinsAreCheckedBeforeAnythingIsPutOnTheDocket() {
        StubResolver resolver = new StubResolver(liveCheckFailure: new IllegalStateException("Koios is down"))

        assertThrows(IllegalStateException) { service(resolver).prepareLock(workLock(fundingUtxos: [reference("e1".repeat(32))])) }

        assertTrue(docket.registered.isEmpty())
    }

    @Test
    void aLockThatNamesNoWorkItemIsRefusedWithoutAskingDocket() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service().prepareLock(workLock(workItem: "  "))
        }

        assertEquals(BountyService.NAME_A_WORK_ITEM, thrown.message)
        assertTrue(docket.registered.isEmpty())
        assertNull(builder.locked)
    }

    @Test
    void aBountyOnAWorkFeedIsListedWithItsItem() {
        StubResolver resolver = new StubResolver()
        BountyDatum onWork = datum()
        onWork.feedName = "work:${ITEM_ID}".toString()
        onWork.subjectHex = "393137323637393035333238393338383330"
        resolver.atAddress = [bountyUtxo(onWork)]

        List<OpenBounty> open = service(resolver).listOpen("preprod")

        assertEquals("Deploys flake", open[0].workItem.title)
        assertEquals([ITEM_ID], docket.looked)
    }

    @Test
    void aBountyOnAnyOtherFeedIsListedWithoutAskingDocket() {
        StubResolver resolver = new StubResolver()
        resolver.atAddress = [bountyUtxo()]

        List<OpenBounty> open = service(resolver).listOpen("preprod")

        assertNull(open[0].workItem)
        assertTrue(docket.looked.isEmpty())
    }

    @Test
    void aWorkBountyWhoseSubjectIsNotItsFeedsItemGetsNoItem() {
        StubResolver resolver = new StubResolver()
        BountyDatum mismatched = datum()
        mismatched.feedName = "work:${ITEM_ID}".toString()
        resolver.atAddress = [bountyUtxo(mismatched)]

        assertNull(service(resolver).listOpen("preprod")[0].workItem)
    }

    @Test
    void theBoardStillListsWorkBountiesWhenDocketCannotBeAsked() {
        StubResolver resolver = new StubResolver()
        BountyDatum onWork = datum()
        onWork.feedName = "work:${ITEM_ID}".toString()
        onWork.subjectHex = "393137323637393035333238393338383330"
        resolver.atAddress = [bountyUtxo(onWork)]
        docket.failure = new IllegalStateException("docket could not describe item: it answered 502")

        List<OpenBounty> open = service(resolver).listOpen("preprod")

        assertEquals(1, open.size())
        assertNull(open[0].workItem)
    }
}
