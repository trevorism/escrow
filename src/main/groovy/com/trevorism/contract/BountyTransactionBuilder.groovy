package com.trevorism.contract

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.api.TransactionEvaluator
import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.EvaluationResult
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.api.DefaultUtxoSupplier
import com.bloxbean.cardano.client.backend.koios.Constants
import com.bloxbean.cardano.client.backend.koios.KoiosBackendService
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.quicktx.QuickTxBuilder
import com.bloxbean.cardano.client.quicktx.ScriptTx
import com.bloxbean.cardano.client.quicktx.Tx
import com.bloxbean.cardano.client.transaction.spec.Transaction
import groovy.transform.TypeChecked
import jakarta.inject.Singleton
import scalus.bloxbean.ScalusTransactionEvaluator
import scalus.cardano.ledger.SlotConfig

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

    String prepareClaim(String networkName, ClaimContext context) {
        Network network = resolveNetwork(networkName)
        requireMatchingNetwork(context.claimantAddress, network)
        requireMatchingNetwork(context.payload.payeeAddress, network)

        if (!context.fundingUtxos) {
            throw new IllegalArgumentException(
                    "The claimant must supply funding utxos; fees cannot come out of the locked reward or the validator rejects the claim")
        }

        ScriptTx scriptTx = new ScriptTx()
                .collectFrom(context.bountyUtxo, BountyCodec.claimRedeemer(context.payload))
                .readFrom(context.feedUtxo)
                .payToAddress(context.payload.payeeAddress, Amount.lovelace(lovelaceOf(context.bountyUtxo)))
                .attachSpendingValidator(contract.script)
        context.fundingUtxos.each { Utxo funding -> scriptTx.collectFrom(funding) }

        Transaction unsigned = quickTxBuilder(network)
                .compose(scriptTx)
                .feePayer(context.claimantAddress)
                .collateralPayer(context.claimantAddress)
                .validFrom(context.validFromSlot)
                .validTo(context.validToSlot)
                .withTxEvaluator(evaluator(network))
                .build()
        requireValidatorAccepts(unsigned, network, [context.bountyUtxo, context.feedUtxo] + context.fundingUtxos)
        return unsigned.serializeToHex()
    }

    String prepareRefund(String networkName, RefundContext context) {
        Network network = resolveNetwork(networkName)
        requireMatchingNetwork(context.funderAddress, network)

        ScriptTx scriptTx = new ScriptTx()
                .collectFrom(context.bountyUtxo, BountyCodec.refundRedeemer())
                .payToAddress(context.funderAddress, Amount.lovelace(lovelaceOf(context.bountyUtxo)))
                .attachSpendingValidator(contract.script)

        Transaction unsigned = quickTxBuilder(network)
                .compose(scriptTx)
                .feePayer(context.funderAddress)
                .collateralPayer(context.funderAddress)
                .validFrom(context.validFromSlot)
                .validTo(context.validToSlot)
                .withRequiredSigners(new Address(context.funderAddress))
                .withTxEvaluator(evaluator(network))
                .build()
        requireValidatorAccepts(unsigned, network, [context.bountyUtxo])
        return unsigned.serializeToHex()
    }

    protected void requireValidatorAccepts(Transaction transaction, Network network, List<Utxo> resolved) {
        Result<List<EvaluationResult>> result
        try {
            result = evaluator(network).evaluateTx(transaction.serialize(), resolved.findAll() as Set<Utxo>)
        } catch (Exception e) {
            throw new IllegalStateException("Could not evaluate the transaction against the validator: ${e.message}", e)
        }
        if (!result.isSuccessful()) {
            throw new IllegalStateException(
                    "The validator rejects this transaction, so submitting it would forfeit collateral: ${result.getResponse()}")
        }
    }

    static BigInteger lovelaceOf(Utxo utxo) {
        Amount lovelace = utxo.amount.find { Amount amount -> amount.unit == "lovelace" }
        if (!lovelace) {
            throw new IllegalArgumentException("The bounty utxo holds no lovelace")
        }
        return lovelace.quantity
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

    protected TransactionEvaluator evaluator(Network network) {
        BackendService backend = backendService(network)
        return new ScalusTransactionEvaluator(
                slotConfig(network),
                backend.getEpochService().getProtocolParameters().getValue(),
                new DefaultUtxoSupplier(backend.getUtxoService()))
    }

    protected static SlotConfig slotConfig(Network network) {
        if (network.networkId == Networks.mainnet().networkId) {
            return SlotConfig.mainnet()
        }
        return network.protocolMagic == Networks.preview().protocolMagic ? SlotConfig.preview() : SlotConfig.preprod()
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
