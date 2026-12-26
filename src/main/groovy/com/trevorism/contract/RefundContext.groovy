package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import groovy.transform.TypeChecked

@TypeChecked
class RefundContext {

    Utxo bountyUtxo
    String funderAddress
    long validFromSlot
    long validToSlot
}
