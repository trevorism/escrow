package com.trevorism.service

import com.bloxbean.cardano.client.common.model.Network
import com.trevorism.contract.CardanoNetwork
import groovy.transform.TypeChecked
import scalus.cardano.ledger.SlotConfig

import java.time.Instant

@TypeChecked
class ValidityWindow {

    static final long LIFETIME_MILLIS = 600_000L
    static final long CLOCK_SKEW_MILLIS = 60_000L

    final long fromSlot
    final long toSlot

    private ValidityWindow(long fromSlot, long toSlot) {
        this.fromSlot = fromSlot
        this.toSlot = toSlot
    }

    static ValidityWindow forClaim(Network network, long nowMillis, long deadline, long staleAfter) {
        long latest = [nowMillis + LIFETIME_MILLIS, deadline, staleAfter].min() as long
        if (latest < nowMillis) {
            throw new IllegalArgumentException(latest == deadline
                    ? "This bounty expired at ${Instant.ofEpochMilli(deadline)} and can only be refunded now"
                    : "This attestation went stale at ${Instant.ofEpochMilli(staleAfter)}; the oracle must publish a newer one")
        }
        return new ValidityWindow(slotAt(network, nowMillis - CLOCK_SKEW_MILLIS), slotAt(network, latest))
    }

    static ValidityWindow forRefund(Network network, long nowMillis, long deadline) {
        if (nowMillis <= deadline) {
            throw new IllegalArgumentException(
                    "This bounty cannot be reclaimed until its deadline at ${Instant.ofEpochMilli(deadline)}")
        }
        long earliest = Math.max(nowMillis - CLOCK_SKEW_MILLIS, deadline + 1_000L)
        return new ValidityWindow(slotAt(network, earliest), slotAt(network, nowMillis + LIFETIME_MILLIS))
    }

    static ValidityWindow forLock(Network network, long nowMillis) {
        return new ValidityWindow(slotAt(network, nowMillis - CLOCK_SKEW_MILLIS), slotAt(network, nowMillis + LIFETIME_MILLIS))
    }

    private static long slotAt(Network network, long posixMillis) {
        SlotConfig config = CardanoNetwork.slotConfig(network)
        return config.instantToSlot(Instant.ofEpochMilli(posixMillis))
    }
}
