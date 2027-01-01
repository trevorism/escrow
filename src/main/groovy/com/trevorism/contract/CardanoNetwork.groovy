package com.trevorism.contract

import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.koios.Constants
import com.bloxbean.cardano.client.backend.koios.KoiosBackendService
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import groovy.transform.TypeChecked
import rest.koios.client.backend.factory.BackendService as KoiosClient
import rest.koios.client.backend.factory.impl.BackendServiceImpl
import scalus.cardano.ledger.SlotConfig

import java.util.concurrent.ConcurrentHashMap

@TypeChecked
class CardanoNetwork {

    static final Set<String> ENABLED = ["preprod", "preview"] as Set<String>

    private static final ConcurrentHashMap<String, BackendService> KOIOS_BACKENDS = new ConcurrentHashMap<>()
    private static final ConcurrentHashMap<String, KoiosClient> KOIOS_CLIENTS = new ConcurrentHashMap<>()

    static Network resolve(String networkName) {
        Network network = known(networkName)
        if (!ENABLED.contains(networkName.toLowerCase())) {
            throw new IllegalArgumentException("Cardano ${networkName.toLowerCase()} is not enabled here yet: bounties " +
                    "run on preprod while the platform is tested")
        }
        return network
    }

    private static Network known(String networkName) {
        switch (networkName?.toLowerCase()) {
            case "mainnet": return Networks.mainnet()
            case "preview": return Networks.preview()
            case "preprod": return Networks.preprod()
            default: throw new IllegalArgumentException("Unknown Cardano network: ${networkName}")
        }
    }

    static boolean isMainnet(Network network) {
        return network.networkId == Networks.mainnet().networkId
    }

    static boolean isPreview(Network network) {
        return !isMainnet(network) && network.protocolMagic == Networks.preview().protocolMagic
    }

    static SlotConfig slotConfig(Network network) {
        if (isMainnet(network)) {
            return SlotConfig.mainnet()
        }
        return isPreview(network) ? SlotConfig.preview() : SlotConfig.preprod()
    }

    static String koiosUrl(Network network) {
        if (isMainnet(network)) {
            return Constants.KOIOS_MAINNET_URL
        }
        return isPreview(network) ? Constants.KOIOS_PREVIEW_URL : Constants.KOIOS_PREPROD_URL
    }

    static BackendService koios(Network network) {
        return KOIOS_BACKENDS.computeIfAbsent(koiosUrl(network)) { String url -> new KoiosBackendService(url) }
    }

    static KoiosClient koiosClient(Network network) {
        return KOIOS_CLIENTS.computeIfAbsent(koiosUrl(network)) { String url -> new BackendServiceImpl(url) }
    }

    static void requireAddressOn(String role, String address, Network network) {
        if (!address) {
            throw new IllegalArgumentException("A ${role} address is required")
        }
        if (isMainnet(network) && !address.startsWith("addr1")) {
            throw new IllegalArgumentException("Expected a mainnet ${role} address (addr1...) but got: ${address}")
        }
        if (!isMainnet(network) && !address.startsWith("addr_test")) {
            throw new IllegalArgumentException("Expected a testnet ${role} address (addr_test...) but got: ${address}")
        }
    }
}
