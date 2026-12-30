package com.trevorism.contract

import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNotSame
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class CardanoNetworkTest {

    static final String TESTNET_ADDRESS = "addr_test1wzql99p0d9u3r6nap6xf39vvrku5rxnufe77lpf6lxydf3sd9xxn2"

    @Test
    void theTestNetworksResolve() {
        assertEquals(Networks.preprod().protocolMagic, CardanoNetwork.resolve("preprod").protocolMagic)
        assertEquals(Networks.preview().protocolMagic, CardanoNetwork.resolve("PREVIEW").protocolMagic)
    }

    @Test
    void mainnetIsRefusedUntilItIsEnabled() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { CardanoNetwork.resolve("Mainnet") }

        assertTrue(thrown.message.contains("mainnet is not enabled here yet"), thrown.message)
    }

    @Test
    void anUnknownNetworkIsRefusedAsUnknown() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { CardanoNetwork.resolve("testnet") }

        assertTrue(thrown.message.contains("Unknown Cardano network"), thrown.message)
    }

    @Test
    void aMissingNetworkIsRefusedAsUnknown() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { CardanoNetwork.resolve(null) }

        assertTrue(thrown.message.contains("Unknown Cardano network"), thrown.message)
    }

    @Test
    void aTestnetAddressIsRefusedOnMainnet() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            CardanoNetwork.requireAddressOn("funder", TESTNET_ADDRESS, Networks.mainnet())
        }

        assertTrue(thrown.message.contains("Expected a mainnet funder address"), thrown.message)
    }

    @Test
    void theHelpersStillDescribeMainnetForTheDayItIsEnabled() {
        assertTrue(CardanoNetwork.isMainnet(Networks.mainnet()))
        assertTrue(CardanoNetwork.koiosUrl(Networks.mainnet()).contains("api.koios.rest"))
    }

    @Test
    void eachNetworkSharesOneKoiosBackendHoweverOftenItIsBuilt() {
        assertSame(CardanoNetwork.koios(Networks.preprod()), CardanoNetwork.koios(Networks.preprod()))
        assertNotSame(CardanoNetwork.koios(Networks.preprod()), CardanoNetwork.koios(Networks.preview()))
    }
}
