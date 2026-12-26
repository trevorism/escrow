package com.trevorism.contract

import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyContractTest {

    static final String AIKEN_SCRIPT_HASH = "b60be23e92ff5e9a65049ebebb3dd539def7e0299081f156402319a0"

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
