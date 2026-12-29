Feature: The deployed service can see public work items through docket
  A funder names an issue instead of a feed, which only works if this deployment can reach docket and
  understand its answer, and if the oracle's feed policy is known before the item's feed exists. Every
  unit test stubs those calls away, so nothing else proves the services still fit

  Scenario: A closed issue is described, and cannot be funded
    Given the escrow application is alive
    When I describe the work item "github:trevorism/attest#16"
    Then docket was reachable and named the item "Publish the attestation payload as transaction metadata"
    And the item is closed, so it cannot be funded

  Scenario: The oracle's feed policy is known before any work item's feed exists
    Given the escrow application is alive
    When I ask which feeds a bounty can be locked against on "preprod"
    Then the oracle was reachable
    And the directory names the policy every feed of the oracle is minted under

  Scenario: Something that is not a docket item id is refused
    Given the escrow application is alive
    When I ask for the resolution of work item "not-an-id"
    Then the work request is refused as a bad request

  Scenario: Check now is read whatever content type the browser labels its empty body with
    Given the escrow application is alive
    When I ask for a check of work item "not-an-id" the way the claim page posts it
    Then the check was read, and refused only because "not-an-id" is not an item id
