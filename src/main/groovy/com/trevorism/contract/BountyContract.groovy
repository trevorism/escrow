package com.trevorism.contract

import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.plutus.blueprint.PlutusBlueprintLoader
import com.bloxbean.cardano.client.plutus.blueprint.PlutusBlueprintUtil
import com.bloxbean.cardano.client.plutus.blueprint.model.PlutusContractBlueprint
import com.bloxbean.cardano.client.plutus.blueprint.model.Validator
import com.bloxbean.cardano.client.plutus.spec.PlutusScript
import com.bloxbean.cardano.client.util.HexUtil
import groovy.transform.Memoized
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class BountyContract {

    static final String BLUEPRINT_RESOURCE = "blueprint/plutus.json"
    static final String VALIDATOR_TITLE = "bounty_escrow.bounty_escrow.spend"

    @Memoized
    PlutusScript getScript() {
        Validator validator = loadValidator()
        return PlutusBlueprintUtil.getPlutusScriptFromCompiledCode(validator.compiledCode, blueprint.preamble.plutusVersion)
    }

    String getScriptHash() {
        return HexUtil.encodeHexString(script.scriptHash)
    }

    String scriptAddress(Network network) {
        return AddressProvider.getEntAddress(script, network).toBech32()
    }

    @Memoized
    protected PlutusContractBlueprint getBlueprint() {
        InputStream stream = getClass().classLoader.getResourceAsStream(BLUEPRINT_RESOURCE)
        if (!stream) {
            throw new IllegalStateException("Missing ${BLUEPRINT_RESOURCE}; the onchain blueprint is copied in by processResources")
        }
        return PlutusBlueprintLoader.loadBlueprint(stream)
    }

    protected Validator loadValidator() {
        Validator validator = blueprint.validators.find { Validator candidate -> candidate.title == VALIDATOR_TITLE }
        if (!validator) {
            throw new IllegalStateException("Blueprint has no validator titled ${VALIDATOR_TITLE}")
        }
        return validator
    }
}
