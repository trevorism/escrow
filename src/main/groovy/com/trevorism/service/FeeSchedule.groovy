package com.trevorism.service

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.FeeOwed
import com.trevorism.model.FeedDirectory
import com.trevorism.model.SettlementFee
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class FeeSchedule {

    private final OracleDirectory directory
    private final SettlementFeeTerms terms
    private final BountyLimits limits

    FeeSchedule(OracleDirectory directory, SettlementFeeTerms terms, BountyLimits limits) {
        this.directory = directory
        this.terms = terms
        this.limits = limits
    }

    FeedDirectory directoryOn(String networkName) {
        FeedDirectory listed = directory.on(networkName)
        listed.settlementFee = feeIn(listed, networkName)
        listed.maxBountyLovelace = limits.capOn(networkName)
        return listed
    }

    FeeOwed owedFor(String networkName, String feedPolicyId, BigInteger rewardLovelace) {
        FeedDirectory listed = directoryOn(networkName)
        SettlementFee fee = listed.settlementFee
        if (!fee || fee.feedPolicyId != feedPolicyId || rewardLovelace < BigInteger.valueOf(listed.minBountyLovelace)) {
            return null
        }
        return new FeeOwed(address: fee.address, lovelace: fee.forReward(rewardLovelace))
    }

    private SettlementFee feeIn(FeedDirectory listed, String networkName) {
        if (!terms.chargedOn(networkName) || listed.problem || !listed.feedPolicyId) {
            return null
        }
        if (!belongsTo(listed.publisherAddress, listed.publisherKeyHash, networkName)) {
            return null
        }
        return new SettlementFee(address: listed.publisherAddress, feedPolicyId: listed.feedPolicyId,
                costLovelace: terms.costLovelace, marginBasisPoints: terms.marginBasisPoints,
                minimumLovelace: terms.minimumLovelace)
    }

    static boolean belongsTo(String address, String keyHash, String networkName) {
        if (!address || !keyHash) {
            return false
        }
        try {
            CardanoNetwork.requireAddressOn("publisher", address, CardanoNetwork.resolve(networkName))
            Credential payment = new Address(address).paymentCredential.orElse(null)
            return payment != null && HexUtil.encodeHexString(payment.bytes) == keyHash
        } catch (Exception ignored) {
            return false
        }
    }
}
