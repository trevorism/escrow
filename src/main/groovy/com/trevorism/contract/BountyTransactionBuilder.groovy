package com.trevorism.contract

import com.bloxbean.cardano.client.api.TransactionEvaluator
import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.EvaluationResult
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.api.DefaultUtxoSupplier
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.quicktx.QuickTxBuilder
import com.bloxbean.cardano.client.quicktx.ScriptTx
import com.bloxbean.cardano.client.quicktx.Tx
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.model.FeeOwed
import groovy.transform.TypeChecked
import jakarta.inject.Singleton
import scalus.bloxbean.ScalusTransactionEvaluator

@Singleton
@TypeChecked
class BountyTransactionBuilder {

    static final int ADA_DECIMALS = 6

    private final BountyContract contract

    BountyTransactionBuilder(BountyContract contract) {
        this.contract = contract
    }

    String prepareLock(String networkName, String funderAddress, BigDecimal ada, BountyDatum datum, long validToSlot,
                       FeeOwed fee = null, List<Utxo> fundingUtxos = []) {
        Network network = CardanoNetwork.resolve(networkName)
        CardanoNetwork.requireAddressOn("funder", funderAddress, network)
        BigInteger reward = toLovelace(ada)
        Tx tx = new Tx()
                .payToContract(contract.scriptAddress(network), Amount.lovelace(reward), BountyCodec.toPlutusData(datum))
        if (fee) {
            tx.payToAddress(fee.address, Amount.lovelace(fee.lovelace))
        }
        if (fundingUtxos) {
            requireCovers(fundingUtxos, reward + (fee ? fee.lovelace : BigInteger.ZERO))
            tx.collectFrom(fundingUtxos)
        }
        tx.from(funderAddress)
        Transaction unsigned = quickTxBuilder(network).compose(tx).validTo(validToSlot).build()
        return unsigned.serializeToHex()
    }

    String prepareClaim(String networkName, ClaimContext context) {
        Network network = CardanoNetwork.resolve(networkName)
        CardanoNetwork.requireAddressOn("claimant", context.claimantAddress, network)
        CardanoNetwork.requireAddressOn("payee", context.payload.payeeAddress, network)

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
        Network network = CardanoNetwork.resolve(networkName)
        CardanoNetwork.requireAddressOn("refund", context.refundAddress, network)

        ScriptTx scriptTx = new ScriptTx()
                .collectFrom(context.bountyUtxo, BountyCodec.refundRedeemer())
                .payToAddress(context.refundAddress, Amount.lovelace(lovelaceOf(context.bountyUtxo)))
                .attachSpendingValidator(contract.script)
        context.fundingUtxos.each { Utxo funding -> scriptTx.collectFrom(funding) }

        List<Utxo> collateral = context.collateralUtxos ?: collateralAmong(context.fundingUtxos)
        QuickTxBuilder.TxContext building = quickTxBuilder(network)
                .compose(scriptTx)
                .feePayer(context.refundAddress)
                .collateralPayer(context.refundAddress)
                .validFrom(context.validFromSlot)
                .validTo(context.validToSlot)
                .withRequiredSigners(HexUtil.decodeHexString(context.funderKeyHash))
                .withTxEvaluator(evaluator(network))
        if (collateral) {
            building.withCollateralInputs(collateral.collect { Utxo utxo ->
                new TransactionInput(utxo.txHash, utxo.outputIndex)
            } as TransactionInput[])
        }
        Transaction unsigned = building.build()
        requireValidatorAccepts(unsigned, network, [context.bountyUtxo] + context.fundingUtxos + collateral)
        return unsigned.serializeToHex()
    }

    static void requireCovers(List<Utxo> coins, BigInteger payingOut) {
        BigInteger held = coins.inject(BigInteger.ZERO) { BigInteger total, Utxo coin -> total + lovelaceHeldBy(coin) }
        if (held < payingOut) {
            throw new IllegalArgumentException("The coins offered hold ${toAda(held)} ADA, but this lock pays out " +
                    "${toAda(payingOut)} ADA before the network fee")
        }
    }

    private static BigInteger lovelaceHeldBy(Utxo coin) {
        Amount lovelace = coin.amount.find { Amount amount -> amount.unit == "lovelace" }
        return lovelace ? lovelace.quantity : BigInteger.ZERO
    }

    static String toAda(BigInteger lovelace) {
        return new BigDecimal(lovelace).movePointLeft(ADA_DECIMALS).stripTrailingZeros().toPlainString()
    }

    static List<Utxo> collateralAmong(List<Utxo> candidates) {
        Utxo largest = candidates.findAll { Utxo utxo -> utxo.amount.every { Amount amount -> amount.unit == "lovelace" } }
                .max { Utxo utxo -> lovelaceOf(utxo) }
        return largest ? [largest] : []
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

    protected QuickTxBuilder quickTxBuilder(Network network) {
        return new QuickTxBuilder(backendService(network))
    }

    protected TransactionEvaluator evaluator(Network network) {
        BackendService backend = backendService(network)
        return new ScalusTransactionEvaluator(
                CardanoNetwork.slotConfig(network),
                backend.getEpochService().getProtocolParameters().getValue(),
                new DefaultUtxoSupplier(backend.getUtxoService()))
    }

    protected BackendService backendService(Network network) {
        return CardanoNetwork.koios(network)
    }
}
