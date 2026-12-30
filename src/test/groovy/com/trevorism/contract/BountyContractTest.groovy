package com.trevorism.contract

import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyContractTest {

    static final String AIKEN_SCRIPT_HASH = "224d64487a1d40a5c1b7ccaa14c345e34c492438e3fe2f89593ace0e"

    private final BountyContract contract = new BountyContract()

    @Test
    void scriptHashMatchesCompiledBlueprint() {
        assertEquals(AIKEN_SCRIPT_HASH, contract.scriptHash)
    }

    @Test
    void preprodAddressIsTestnetTagged() {
        assertTrue(contract.scriptAddress(Networks.testnet()).startsWith("addr_test1"))
    }

    @Test
    void mainnetAddressIsMainnetTagged() {
        assertTrue(contract.scriptAddress(Networks.mainnet()).startsWith("addr1"))
    }

    @Test
    void addressesDifferByNetwork() {
        assertTrue(contract.scriptAddress(Networks.testnet()) != contract.scriptAddress(Networks.mainnet()))
    }
}
