package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String boardBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://escrow.trade.trevorism.com"

def boardResponse
def boardStatus

When(/I ask which bounties are open on {string}/) { String network ->
    HttpURLConnection connection = new URL("${boardBaseUrl}/api/bounty?network=${network}").openConnection()
    connection.requestMethod = "GET"
    boardStatus = connection.responseCode
    boardResponse = boardStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

Then(/the open bounties come back as a list/) { ->
    assert boardStatus == 200, "${boardStatus}: ${boardResponse}"
    assert boardResponse?.trim() ==~ /(?s)\[.*\]/, boardResponse
}

Then(/every open bounty names when it opened and none names a staleness/) { ->
    assert boardStatus == 200, "${boardStatus}: ${boardResponse}"
    int bounties = (boardResponse =~ /"utxo"\s*:/).size()
    int stamped = (boardResponse =~ /"openedAt"\s*:\s*[1-9][0-9]*/).size()
    assert stamped == bounties, boardResponse
    assert !boardResponse.contains("maxStaleness"), boardResponse
}
