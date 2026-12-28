Feature: The deployed service serves the compiled validator
  A bounty is only reclaimable at the address its validator hashes to, so the
  deployment must serve the same validator this repository builds and pins

  Scenario: The preprod bounty address is derived from the pinned validator
    Given the escrow application is alive
    When I ask where bounties live on "preprod"
    Then the address is tagged for a test network
    And the validator hash is "81f2942f697911ea7d0e8c98958c1db9419a7c4e7def853af988d4c6"

  Scenario: The mainnet bounty address comes from the same validator
    Given the escrow application is alive
    When I ask where bounties live on "mainnet"
    Then the address is tagged for mainnet
    And the validator hash is "81f2942f697911ea7d0e8c98958c1db9419a7c4e7def853af988d4c6"

  Scenario: An unknown network is rejected rather than guessed at
    Given the escrow application is alive
    When I ask where bounties live on "testnet-3"
    Then the request is refused as a bad request
