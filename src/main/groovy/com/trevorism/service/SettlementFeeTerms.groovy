package com.trevorism.service

import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class SettlementFeeTerms {

    final Set<String> networks
    final long costLovelace
    final long marginBasisPoints
    final long minimumLovelace

    SettlementFeeTerms(@Value('${escrow.settlement-fee.networks:}') String networks,
                       @Value('${escrow.settlement-fee.cost-lovelace:600000}') long costLovelace,
                       @Value('${escrow.settlement-fee.margin-basis-points:100}') long marginBasisPoints,
                       @Value('${escrow.settlement-fee.minimum-lovelace:1000000}') long minimumLovelace) {
        this.networks = (networks ?: "").split(",").collect { String name -> name.trim().toLowerCase() }
                .findAll { String name -> name } as Set<String>
        this.costLovelace = costLovelace
        this.marginBasisPoints = marginBasisPoints
        this.minimumLovelace = minimumLovelace
    }

    boolean chargedOn(String networkName) {
        return networkName?.trim()?.toLowerCase() in networks
    }
}
