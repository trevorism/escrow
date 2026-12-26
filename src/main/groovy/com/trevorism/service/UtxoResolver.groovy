package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.koios.KoiosBackendService
import com.bloxbean.cardano.client.common.model.Network
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.UtxoReference
import groovy.transform.Memoized
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class UtxoResolver {

    Utxo resolve(Network network, String role, UtxoReference reference) {
        if (!reference?.txHash) {
            throw new IllegalArgumentException("A ${role} utxo reference is required")
        }
        Result<Utxo> result
        try {
            result = backendService(network).utxoService.getTxOutput(reference.txHash, reference.outputIndex)
        } catch (Exception e) {
            throw new IllegalStateException("Could not look up the ${role} utxo ${reference.describe()}: ${e.message}", e)
        }
        if (!result.isSuccessful() || !result.value) {
            throw new IllegalArgumentException("No such ${role} utxo on this network: ${reference.describe()}")
        }
        return result.value
    }

    List<Utxo> resolveAll(Network network, String role, List<UtxoReference> references) {
        return (references ?: []).collect { UtxoReference reference -> resolve(network, role, reference) }
    }

    @Memoized
    protected BackendService backendService(Network network) {
        return new KoiosBackendService(CardanoNetwork.koiosUrl(network))
    }
}
