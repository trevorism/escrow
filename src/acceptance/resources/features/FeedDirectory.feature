Feature: The deployed service can see what the oracle has published
  A funder picks a feed instead of transcribing a policy id, which only works
  if this deployment can reach attest and understand its answer. Every unit
  test stubs that call away, so nothing else proves the two services still fit

  Scenario: The feed directory names the oracle and what it has open
    Given the escrow application is alive
    When I ask which feeds a bounty can be locked against on "preprod"
    Then the oracle was reachable
    And the feeds belong to a named publisher
    And a feed is offered with a policy id and a subject

  Scenario: Preprod names what locking costs up front and pays it to the oracle itself
    Given the escrow application is alive
    When I ask which feeds a bounty can be locked against on "preprod"
    Then the oracle was reachable
    And a settlement fee is named and paid to the publisher's own address

  Scenario: An unknown network is refused before the oracle is asked
    Given the escrow application is alive
    When I ask which feeds a bounty can be locked against on "testnet-3"
    Then the feed directory request is refused as a bad request
