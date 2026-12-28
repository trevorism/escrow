package com.trevorism.contract

import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyContractTest {

    static final String AIKEN_SCRIPT_HASH = "81f2942f697911ea7d0e8c98958c1db9419a7c4e7def853af988d4c6"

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
