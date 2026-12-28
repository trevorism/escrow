package com.trevorism.model

import groovy.transform.Immutable

@Immutable
class FeeOwed {
    String address
    BigInteger lovelace
}
