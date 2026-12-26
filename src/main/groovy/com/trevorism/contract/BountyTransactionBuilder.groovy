package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.koios.Constants
import com.bloxbean.cardano.client.backend.koios.KoiosBackendService
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.quicktx.QuickTxBuilder
import com.bloxbean.cardano.client.quicktx.Tx
import com.bloxbean.cardano.client.transaction.spec.Transaction
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class BountyTransactionBuilder {

    static final int ADA_DECIMALS = 6

    private final BountyContract contract

    BountyTransactionBuilder(BountyContract contract) {
        this.contract = contract
    }

    String prepareLock(String networkName, String funderAddress, BigDecimal ada, BountyDatum datum, long validToSlot) {
        Network network = resolveNetwork(networkName)
        requireMatchingNetwork(funderAddress, network)
        Tx tx = new Tx()
                .payToContract(contract.scriptAddress(network), Amount.lovelace(toLovelace(ada)), BountyCodec.toPlutusData(datum))
                .from(funderAddress)
        Transaction unsigned = quickTxBuilder(network).compose(tx).validTo(validToSlot).build()
        return unsigned.serializeToHex()
    }

    static BigInteger toLovelace(BigDecimal ada) {
        if (ada == null || ada <= BigDecimal.ZERO) {
            throw new IllegalArgumentException("A bounty reward must be greater than zero")
        }
        return ada.movePointRight(ADA_DECIMALS).toBigIntegerExact()
    }

    static Network resolveNetwork(String networkName) {
        switch (networkName?.toLowerCase()) {
            case "mainnet": return Networks.mainnet()
            case "preview": return Networks.preview()
            case "preprod": return Networks.preprod()
            default: throw new IllegalArgumentException("Unknown Cardano network: ${networkName}")
        }
    }

    static void requireMatchingNetwork(String address, Network network) {
        if (!address) {
            throw new IllegalArgumentException("A funder address is required")
        }
        boolean mainnet = network.networkId == Networks.mainnet().networkId
        if (mainnet && !address.startsWith("addr1")) {
            throw new IllegalArgumentException("Expected a mainnet address (addr1...) but got: ${address}")
        }
        if (!mainnet && !address.startsWith("addr_test")) {
            throw new IllegalArgumentException("Expected a testnet address (addr_test...) but got: ${address}")
        }
    }

    protected QuickTxBuilder quickTxBuilder(Network network) {
        return new QuickTxBuilder(backendService(network))
    }

    protected BackendService backendService(Network network) {
        return new KoiosBackendService(koiosUrl(network))
    }

    private static String koiosUrl(Network network) {
        if (network.networkId == Networks.mainnet().networkId) {
            return Constants.KOIOS_MAINNET_URL
        }
        return network.protocolMagic == Networks.preview().protocolMagic ? Constants.KOIOS_PREVIEW_URL : Constants.KOIOS_PREPROD_URL
    }
}
