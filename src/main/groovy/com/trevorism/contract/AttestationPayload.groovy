package com.trevorism.contract

import groovy.transform.TypeChecked
import io.micronaut.core.annotation.Introspected

@Introspected
@TypeChecked
class AttestationPayload {

    String feedId
    String subjectHex
    String result
    String payeeAddress
    long observedAt
    String nonceHex
}
