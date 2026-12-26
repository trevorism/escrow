package com.trevorism.contract

import groovy.transform.TypeChecked

@TypeChecked
class BountyDatum {

    String funderKeyHash
    String feedPolicyId
    String feedName
    String subjectHex
    String required
    long deadline
    long maxStaleness
}
