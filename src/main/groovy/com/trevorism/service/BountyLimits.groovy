package com.trevorism.service

import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class BountyLimits {

    static final BountyLimits NONE = new BountyLimits(0L, 0L, 0L)

    private final Map<String, Long> caps

    BountyLimits(@Value('${escrow.max-bounty-lovelace.mainnet:0}') long mainnet,
                 @Value('${escrow.max-bounty-lovelace.preprod:0}') long preprod,
                 @Value('${escrow.max-bounty-lovelace.preview:0}') long preview) {
        this.caps = [mainnet: mainnet, preprod: preprod, preview: preview].asImmutable()
    }

    long capOn(String networkName) {
        return caps[networkName?.toLowerCase()] ?: 0L
    }

    void requireWithin(String networkName, BigInteger rewardLovelace) {
        long cap = capOn(networkName)
        if (cap > 0 && rewardLovelace > BigInteger.valueOf(cap)) {
            String most = new BigDecimal(cap).movePointLeft(6).stripTrailingZeros().toPlainString()
            throw new IllegalArgumentException("A bounty on ${networkName.toLowerCase()} can hold at most ${most} ADA " +
                    "while the platform is new; lock ${most} ADA or less")
        }
    }
}
