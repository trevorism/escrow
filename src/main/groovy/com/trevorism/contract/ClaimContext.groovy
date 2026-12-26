package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import groovy.transform.TypeChecked

@TypeChecked
class ClaimContext {

    Utxo bountyUtxo
    Utxo feedUtxo
    List<Utxo> fundingUtxos
    AttestationPayload payload
    String claimantAddress
    long validFromSlot
    long validToSlot
}
