package com.trevorism.contract

import groovy.transform.TypeChecked

@TypeChecked
class AttestationPayload {

    String feedId
    String subjectHex
    String result
    String payeeAddress
    long observedAt
    String nonceHex
}
