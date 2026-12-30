Feature: The deployed service serves the compiled validator
  A bounty is only reclaimable at the address its validator hashes to, so the
  deployment must serve the same validator this repository builds and pins

  Scenario: The preprod bounty address is derived from the pinned validator
    Given the escrow application is alive
    When I ask where bounties live on "preprod"
    Then the address is tagged for a test network
    And the validator hash is "224d64487a1d40a5c1b7ccaa14c345e34c492438e3fe2f89593ace0e"

  Scenario: Mainnet is refused until it is deliberately enabled
    Given the escrow application is alive
    When I ask where bounties live on "mainnet"
    Then the request is refused because mainnet is not enabled yet

  Scenario: An unknown network is rejected rather than guessed at
    Given the escrow application is alive
    When I ask where bounties live on "testnet-3"
    Then the request is refused as a bad request
