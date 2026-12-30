package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String scriptBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://escrow.trade.trevorism.com"

def scriptResponse
def scriptStatus

When(/I ask where bounties live on {string}/) { String network ->
    HttpURLConnection connection = new URL("${scriptBaseUrl}/api/bounty/script?network=${network}").openConnection()
    connection.requestMethod = "GET"
    scriptStatus = connection.responseCode
    scriptResponse = scriptStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/the address is tagged for a test network/) { ->
    assert scriptStatus == 200
    assert scriptResponse.contains('"address":"addr_test1')
}

Then(/the request is refused because mainnet is not enabled yet/) { ->
    assert scriptStatus == 400, "${scriptStatus}: ${scriptResponse}"
    assert scriptResponse?.contains("mainnet is not enabled here yet"), scriptResponse
}

Then(/the validator hash is {string}/) { String expected ->
    assert scriptResponse.contains("\"scriptHash\":\"${expected}\"")
}

Then(/the request is refused as a bad request/) { ->
    assert scriptStatus == 400
    assert scriptResponse?.contains("Unknown Cardano network")
}
