package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import groovy.transform.TypeChecked

@TypeChecked
class RefundContext {

    Utxo bountyUtxo
    String funderKeyHash
    String refundAddress
    List<Utxo> fundingUtxos = []
    List<Utxo> collateralUtxos = []
    long validFromSlot
    long validToSlot
}
