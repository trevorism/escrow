Feature: The deployment can say which bounties are open
  The board and the oracle both read this list, and a validator that has never
  held a bounty must read as an empty board rather than a failed lookup

  Scenario: Preprod's open bounties come back as a list
    Given the escrow application is alive
    When I ask which bounties are open on "preprod"
    Then the open bounties come back as a list

  Scenario: Every open bounty says when it opened, because that decides what can settle it
    Given the escrow application is alive
    When I ask which bounties are open on "preprod"
    Then every open bounty names when it opened and none names a staleness
