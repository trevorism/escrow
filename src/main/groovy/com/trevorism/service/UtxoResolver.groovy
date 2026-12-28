package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.model.AssetAddress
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

    static final String LOVELACE = "lovelace"
    static final BigInteger FUNDING_TARGET_LOVELACE = BigInteger.valueOf(10_000_000L)
    static final int MAX_FUNDING_INPUTS = 5
    static final int UTXO_PAGE_SIZE = 100
    static final int FIRST_PAGE = 1
    static final int KOIOS_EMPTY_LIST_CODE = 404
    static final String KOIOS_EMPTY_LIST_RESPONSE = "Response Body is Empty"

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

    List<Utxo> selectFunding(Network network, String address, BigInteger target = FUNDING_TARGET_LOVELACE) {
        List<Utxo> ranked = utxosAt(network, address).sort { Utxo left, Utxo right ->
            int byPurity = Boolean.compare(carriesTokens(left), carriesTokens(right))
            byPurity != 0 ? byPurity : lovelaceOf(right) <=> lovelaceOf(left)
        }
        List<Utxo> chosen = []
        BigInteger gathered = BigInteger.ZERO
        for (Utxo candidate : ranked) {
            if (gathered >= target || chosen.size() >= MAX_FUNDING_INPUTS) {
                break
            }
            chosen << candidate
            gathered += lovelaceOf(candidate)
        }
        if (gathered < target) {
            throw new IllegalArgumentException(
                    "This address cannot cover the fee and collateral: ${address} holds ${gathered} lovelace " +
                            "across its ${MAX_FUNDING_INPUTS} largest outputs, and at least ${target} is needed")
        }
        return chosen
    }

    Utxo findHolderOf(Network network, String unit) {
        List<AssetAddress> holders = holdersOf(network, unit)
        if (!holders) {
            throw new IllegalArgumentException(
                    "Nothing on this network holds ${unit}; that feed has either never been opened or has been retired")
        }
        String address = (holders.find { AssetAddress holder -> holder.quantity == "1" } ?: holders.first()).address
        Utxo holder = utxosAt(network, address).find { Utxo utxo -> utxo.amount.any { Amount amount -> amount.unit == unit } }
        if (!holder) {
            throw new IllegalStateException(
                    "${address} is recorded as holding ${unit} but none of its outputs do; the chain index is behind")
        }
        return holder
    }

    protected List<AssetAddress> holdersOf(Network network, String unit) {
        Result<List<AssetAddress>> result
        try {
            result = backendService(network).assetService.getAllAssetAddresses(unit)
        } catch (Exception e) {
            throw new IllegalStateException("Could not look up who holds ${unit}: ${e.message}", e)
        }
        return result.isSuccessful() ? (result.value ?: []) : []
    }

    List<Utxo> outputsAt(Network network, String address) {
        return utxosAt(network, address)
    }

    protected List<Utxo> utxosAt(Network network, String address) {
        if (!address) {
            throw new IllegalArgumentException("An address is required to find outputs to spend")
        }
        Result<List<Utxo>> result
        try {
            result = backendService(network).utxoService.getUtxos(address, UTXO_PAGE_SIZE, FIRST_PAGE)
        } catch (Exception e) {
            throw new IllegalStateException("Could not look up the outputs at ${address}: ${e.message}", e)
        }
        return outputsIn(result, address)
    }

    static List<Utxo> outputsIn(Result<List<Utxo>> result, String address) {
        if (result.isSuccessful() || neverUsed(result)) {
            return result.value ?: []
        }
        throw new IllegalStateException("Could not look up the outputs at ${address}: ${result.response}")
    }

    private static boolean neverUsed(Result<List<Utxo>> result) {
        return result.code == KOIOS_EMPTY_LIST_CODE && result.response == KOIOS_EMPTY_LIST_RESPONSE
    }

    static boolean carriesTokens(Utxo utxo) {
        return utxo.amount.any { Amount amount -> amount.unit != LOVELACE }
    }

    static BigInteger lovelaceOf(Utxo utxo) {
        Amount lovelace = utxo.amount.find { Amount amount -> amount.unit == LOVELACE }
        return lovelace ? lovelace.quantity : BigInteger.ZERO
    }

    @Memoized
    protected BackendService backendService(Network network) {
        return new KoiosBackendService(CardanoNetwork.koiosUrl(network))
    }
}
