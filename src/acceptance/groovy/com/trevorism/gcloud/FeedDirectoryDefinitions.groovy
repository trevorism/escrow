package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String directoryBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://escrow.trade.trevorism.com"

def directoryResponse
def directoryStatus

When(/I ask which feeds a bounty can be locked against on {string}/) { String network ->
    HttpURLConnection connection = new URL("${directoryBaseUrl}/api/bounty/feeds?network=${network}").openConnection()
    connection.requestMethod = "GET"
    directoryStatus = connection.responseCode
    directoryResponse = directoryStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/the oracle was reachable/) { ->
    assert directoryStatus == 200, "${directoryStatus}: ${directoryResponse}"
    assert !(directoryResponse =~ /"problem"\s*:\s*"/), directoryResponse
}

Then(/the feeds belong to a named publisher/) { ->
    assert directoryResponse =~ /"publisherKeyHash"\s*:\s*"[0-9a-f]{56}"/, directoryResponse
}

Then(/a feed is offered with a policy id and a subject/) { ->
    assert directoryResponse =~ /"feedName"\s*:\s*"[^"]+"/, directoryResponse
    assert directoryResponse =~ /"feedPolicyId"\s*:\s*"[0-9a-f]{56}"/, directoryResponse
    assert directoryResponse =~ /"subjectHex"\s*:\s*"[0-9a-f]+"/, directoryResponse
}

Then(/a settlement fee is named and paid to the publisher's own address/) { ->
    def publisher = directoryResponse =~ /"publisherAddress"\s*:\s*"(addr_test1[0-9a-z]+)"/
    assert publisher.find(), directoryResponse
    String address = publisher.group(1)
    assert directoryResponse =~ /"settlementFee"\s*:\s*\{[^}]*"address"\s*:\s*"${address}"/, directoryResponse
    assert directoryResponse =~ /"settlementFee"\s*:\s*\{[^}]*"marginBasisPoints"\s*:\s*[0-9]+/, directoryResponse
}

Then(/the feed directory request is refused as a bad request/) { ->
    assert directoryStatus == 400, "${directoryStatus}: ${directoryResponse}"
    assert directoryResponse?.contains("Unknown Cardano network"), directoryResponse
}

Then(/the directory names the policy every feed of the oracle is minted under/) { ->
    assert directoryResponse =~ /"feedPolicyId"\s*:\s*"[0-9a-f]{56}"\s*,\s*"feeds"/, directoryResponse
}
