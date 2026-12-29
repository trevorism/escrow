package com.trevorism.gcloud

this.metaClass.mixin(io.cucumber.groovy.Hooks)
this.metaClass.mixin(io.cucumber.groovy.EN)

String workBaseUrl = System.getenv("ACCEPTANCE_BASE_URL") ?: "https://escrow.trade.trevorism.com"

def workStatus
def workResponse

def askEscrow = { String path ->
    HttpURLConnection connection = new URL("${workBaseUrl}${path}").openConnection() as HttpURLConnection
    connection.requestMethod = "GET"
    workStatus = connection.responseCode
    workResponse = workStatus < 400 ? connection.inputStream.text : connection.errorStream?.text
}

When(/I describe the work item {string}/) { String ref ->
    askEscrow("/api/work/item?ref=${URLEncoder.encode(ref, "UTF-8")}")
}

Then(/docket was reachable and named the item {string}/) { String title ->
    assert workStatus == 200, "${workStatus}: ${workResponse}"
    assert workResponse.contains(title), workResponse
}

Then(/the item is closed, so it cannot be funded/) { ->
    assert workResponse =~ /"state"\s*:\s*"closed"/, workResponse
    assert workResponse =~ /"fundable"\s*:\s*false/, workResponse
}

When(/I ask for the resolution of work item {string}/) { String id ->
    askEscrow("/api/work/item/${id}/resolution")
}

Then(/the work request is refused as a bad request/) { ->
    assert workStatus == 400, "${workStatus}: ${workResponse}"
}
