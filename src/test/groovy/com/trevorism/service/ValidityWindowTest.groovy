package com.trevorism.service

import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test
import scalus.cardano.ledger.SlotConfig

import java.time.Instant

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ValidityWindowTest {

    static final Network PREPROD = Networks.preprod()
    static final long NOW = 1767139200000L
    static final long HOUR = 3_600_000L

    static long slotAt(long posixMillis) {
        return SlotConfig.preprod().instantToSlot(Instant.ofEpochMilli(posixMillis))
    }

    @Test
    void aClaimEndsAtTheTransactionLifetimeWhenNothingElseBinds() {
        ValidityWindow window = ValidityWindow.forClaim(PREPROD, NOW, NOW + HOUR, NOW + HOUR)

        assertEquals(slotAt(NOW - ValidityWindow.CLOCK_SKEW_MILLIS), window.fromSlot)
        assertEquals(slotAt(NOW + ValidityWindow.LIFETIME_MILLIS), window.toSlot)
    }

    @Test
    void aClaimEndsAtTheDeadlineWhenTheBountyExpiresSooner() {
        long deadline = NOW + 60_000L
        ValidityWindow window = ValidityWindow.forClaim(PREPROD, NOW, deadline, NOW + HOUR)

        assertEquals(slotAt(deadline), window.toSlot)
    }

    @Test
    void aClaimEndsWhenTheAttestationGoesStaleIfThatComesFirst() {
        long staleAfter = NOW + 30_000L
        ValidityWindow window = ValidityWindow.forClaim(PREPROD, NOW, NOW + HOUR, staleAfter)

        assertEquals(slotAt(staleAfter), window.toSlot)
    }

    @Test
    void aClaimAfterTheDeadlineSaysToRefundInstead() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            ValidityWindow.forClaim(PREPROD, NOW, NOW - HOUR, NOW + HOUR)
        }
        assertTrue(thrown.message.contains("refunded"), thrown.message)
    }

    @Test
    void aClaimOnAStaleAttestationAsksForANewerOne() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            ValidityWindow.forClaim(PREPROD, NOW, NOW + HOUR, NOW - HOUR)
        }
        assertTrue(thrown.message.contains("newer"), thrown.message)
    }

    @Test
    void aRefundStartsAfterTheDeadlineEvenWhenTheSkewWouldReachBackPastIt() {
        long deadline = NOW - 1_000L
        ValidityWindow window = ValidityWindow.forRefund(PREPROD, NOW, deadline)

        assertTrue(window.fromSlot > slotAt(deadline),
                "the validator requires the window to start strictly after the deadline")
    }

    @Test
    void aRefundLongAfterTheDeadlineUsesTheOrdinarySkew() {
        long deadline = NOW - HOUR
        ValidityWindow window = ValidityWindow.forRefund(PREPROD, NOW, deadline)

        assertEquals(slotAt(NOW - ValidityWindow.CLOCK_SKEW_MILLIS), window.fromSlot)
    }

    @Test
    void aRefundBeforeTheDeadlineIsRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            ValidityWindow.forRefund(PREPROD, NOW, NOW + HOUR)
        }
        assertTrue(thrown.message.contains("cannot be reclaimed until"), thrown.message)
    }

    @Test
    void mainnetAndPreprodDisagreeAboutWhichSlotAGivenInstantIs() {
        ValidityWindow preprod = ValidityWindow.forLock(PREPROD, NOW)
        ValidityWindow mainnet = ValidityWindow.forLock(Networks.mainnet(), NOW)

        assertTrue(preprod.toSlot != mainnet.toSlot, "each network has its own slot zero")
    }
}
