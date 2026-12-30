use aiken/cbor
use aiken/collection/list
use aiken/crypto.{VerificationKeyHash, blake2b_256}
use aiken/interval
use cardano/address.{Address, Inline, Script, VerificationKey}
use cardano/assets.{AssetName, Assets, PolicyId, flatten, merge, quantity_of}
use cardano/transaction.{
  InlineDatum, Input, NoDatum, Output, OutputReference, Transaction, find_input,
}
use trevorism/bounty.{
  AttestationDatum, AttestationPayload, BountyDatum, BountyRedeemer, Claim,
  Refund, earliest_time, latest_time, payload_matches, satisfies,
}

fn feed_reference(
  reference_inputs: List<Input>,
  bounty: BountyDatum,
) -> AttestationDatum {
  expect Some(feed) = list.find(
    reference_inputs,
    fn(input) {
      quantity_of(input.output.value, bounty.feed_policy, bounty.feed_name) == 1
    },
  )
  expect InlineDatum(raw) = feed.output.datum
  expect attestation: AttestationDatum = raw
  attestation
}

fn paid_to(outputs: List<Output>, recipient: Address) -> Assets {
  list.reduce(
    outputs,
    assets.zero,
    fn(total, output) {
      if output.address == recipient {
        merge(total, output.value)
      } else {
        total
      }
    },
  )
}

fn covers(paid: Assets, owed: Assets) -> Bool {
  list.all(
    flatten(owed),
    fn(asset) {
      let (policy, name, quantity) = asset
      quantity_of(paid, policy, name) >= quantity
    },
  )
}

validator bounty_escrow {
  spend(
    datum: Option<BountyDatum>,
    redeemer: BountyRedeemer,
    own_ref: OutputReference,
    self: Transaction,
  ) {
    expect Some(bounty) = datum
    expect Some(own_input) = find_input(self.inputs, own_ref)
    let own_credential = own_input.output.address.payment_credential

    expect [_only_one] = list.filter(
      self.inputs,
      fn(input) { input.output.address.payment_credential == own_credential },
    )

    when redeemer is {
      Claim { payload } -> {
        let attestation = feed_reference(self.reference_inputs, bounty)
        let now = latest_time(self.validity_range)

        and {
          payload_matches(payload, attestation),
          satisfies(payload, bounty),
          now <= bounty.deadline,
          attestation.observed_at >= bounty.opened_at,
          covers(paid_to(self.outputs, payload.payee), own_input.output.value),
        }
      }

      Refund -> and {
          list.has(self.extra_signatories, bounty.funder),
          earliest_time(self.validity_range) > bounty.deadline,
        }
    }
  }

  else(_) {
    fail
  }
}

const funder: VerificationKeyHash = #"a1a1"

const feed_policy: PolicyId = #"b2b2"

const feed_name: AssetName = "testsuite:acceptance"

const commit: ByteArray = #"deadbeef"

const escrow_address: Address =
  Address { payment_credential: Script(#"c3c3"), stake_credential: None }

const payee_address: Address =
  Address {
    payment_credential: VerificationKey(#"e5e5"),
    stake_credential: None,
  }

const feed_address: Address =
  Address { payment_credential: Script(#"f6f6"), stake_credential: None }

const own_ref: OutputReference =
  OutputReference { transaction_id: #"d4d4", output_index: 0 }

const reward: Int = 50_000_000

fn base_bounty() -> BountyDatum {
  BountyDatum {
    funder,
    feed_policy,
    feed_name,
    subject: commit,
    required: "pass",
    deadline: 10_000,
    opened_at: 4_000,
  }
}

fn base_payload() -> AttestationPayload {
  AttestationPayload {
    feed_id: feed_name,
    subject: commit,
    result: "pass",
    payee: payee_address,
    observed_at: 5_000,
    nonce: #"01",
  }
}

fn attestation_for(payload: AttestationPayload) -> AttestationDatum {
  AttestationDatum {
    feed_id: payload.feed_id,
    subject: payload.subject,
    claim_hash: blake2b_256(cbor.serialise(payload)),
    observed_at: payload.observed_at,
    sequence: 1,
  }
}

fn escrow_input(index: Int) -> Input {
  Input {
    output_reference: OutputReference {
      transaction_id: #"d4d4",
      output_index: index,
    },
    output: Output {
      address: escrow_address,
      value: assets.from_lovelace(reward),
      datum: InlineDatum(base_bounty()),
      reference_script: None,
    },
  }
}

fn feed_input(attestation: AttestationDatum, qty: Int) -> Input {
  Input {
    output_reference: OutputReference {
      transaction_id: #"aaaa",
      output_index: 0,
    },
    output: Output {
      address: feed_address,
      value: assets.from_lovelace(2_000_000)
        |> assets.add(feed_policy, feed_name, qty),
      datum: InlineDatum(attestation),
      reference_script: None,
    },
  }
}

fn payment(recipient: Address, amount: Int) -> Output {
  Output {
    address: recipient,
    value: assets.from_lovelace(amount),
    datum: NoDatum,
    reference_script: None,
  }
}

fn claim_tx(
  attestation: AttestationDatum,
  outputs: List<Output>,
  now: Int,
) -> Transaction {
  Transaction {
    ..transaction.placeholder,
    inputs: [escrow_input(0)],
    reference_inputs: [feed_input(attestation, 1)],
    outputs,
    validity_range: interval.between(now - 100, now),
  }
}

fn call(redeemer: BountyRedeemer, tx: Transaction) -> Bool {
  bounty_escrow.spend(Some(base_bounty()), redeemer, own_ref, tx)
}

fn claim_with(
  payload: AttestationPayload,
  attestation: AttestationDatum,
) -> Bool {
  call(
    Claim { payload },
    claim_tx(attestation, [payment(payee_address, reward)], 6_000),
  )
}

test claim_succeeds() {
  let payload = base_payload()
  claim_with(payload, attestation_for(payload))
}

test claim_rejects_failing_result() {
  let payload = AttestationPayload { ..base_payload(), result: "fail" }
  !claim_with(payload, attestation_for(payload))
}

test claim_rejects_wrong_subject() {
  let payload = AttestationPayload { ..base_payload(), subject: #"cafe" }
  !claim_with(payload, attestation_for(payload))
}

test claim_rejects_tampered_payee() {
  let genuine = base_payload()
  let tampered = AttestationPayload {
    ..genuine,
    payee: Address {
      payment_credential: VerificationKey(#"bad0"),
      stake_credential: None,
    },
  }
  !call(
    Claim { payload: tampered },
    claim_tx(
      attestation_for(genuine),
      [
        payment(
          Address {
            payment_credential: VerificationKey(#"bad0"),
            stake_credential: None,
          },
          reward,
        ),
      ],
      6_000,
    ),
  )
}

fn claim_observed_at(observed_at: Int, now: Int) -> Bool {
  let payload = AttestationPayload { ..base_payload(), observed_at }
  call(
    Claim { payload },
    claim_tx(attestation_for(payload), [payment(payee_address, reward)], now),
  )
}

test claim_rejects_an_attestation_observed_before_the_bounty_opened() {
  !claim_observed_at(1, 6_000)
}

test claim_rejects_an_observation_a_moment_before_the_bounty_opened() {
  !claim_observed_at(3_999, 6_000)
}

test claim_accepts_an_observation_made_the_moment_the_bounty_opened() {
  claim_observed_at(4_000, 6_000)
}

test claim_still_pays_long_after_the_qualifying_observation() {
  claim_observed_at(4_001, 9_999)
}

test claim_pays_at_the_deadline_itself() {
  claim_observed_at(5_000, 10_000)
}

test claim_rejects_after_deadline() {
  let payload = base_payload()
  !call(
    Claim { payload },
    claim_tx(attestation_for(payload), [payment(payee_address, reward)], 20_000),
  )
}

test claim_rejects_underpayment() {
  let payload = base_payload()
  !call(
    Claim { payload },
    claim_tx(
      attestation_for(payload),
      [payment(payee_address, reward - 1)],
      6_000,
    ),
  )
}

test claim_rejects_payment_to_other_address() {
  let payload = base_payload()
  !call(
    Claim { payload },
    claim_tx(
      attestation_for(payload),
      [
        payment(
          Address {
            payment_credential: VerificationKey(#"bad0"),
            stake_credential: None,
          },
          reward,
        ),
      ],
      6_000,
    ),
  )
}

test claim_rejects_two_script_inputs() fail {
  let payload = base_payload()
  let tx = Transaction {
    ..claim_tx(
      attestation_for(payload),
      [payment(payee_address, reward * 2)],
      6_000,
    ),
    inputs: [escrow_input(0), escrow_input(1)],
  }
  call(Claim { payload }, tx)
}

const stake_variant_address: Address =
  Address {
    payment_credential: Script(#"c3c3"),
    stake_credential: Some(Inline(VerificationKey(#"5555"))),
  }

const badge_policy: PolicyId = #"7070"

const badge_name: AssetName = "badge"

fn escrow_input_holding(
  index: Int,
  address: Address,
  value: assets.Assets,
) -> Input {
  Input {
    output_reference: OutputReference {
      transaction_id: #"d4d4",
      output_index: index,
    },
    output: Output {
      address,
      value,
      datum: InlineDatum(base_bounty()),
      reference_script: None,
    },
  }
}

fn paying(recipient: Address, value: assets.Assets) -> Output {
  Output { address: recipient, value, datum: NoDatum, reference_script: None }
}

test claim_rejects_a_second_bounty_at_a_stake_variant_of_the_script_address() fail {
  let payload = base_payload()
  let tx = Transaction {
    ..claim_tx(
      attestation_for(payload),
      [payment(payee_address, reward)],
      6_000,
    ),
    inputs: [
      escrow_input(0),
      escrow_input_holding(
        1,
        stake_variant_address,
        assets.from_lovelace(reward),
      ),
    ],
  }
  call(Claim { payload }, tx)
}

fn claim_of_a_bounty_holding_a_badge(outputs: List<Output>) -> Bool {
  let payload = base_payload()
  let holding = assets.from_lovelace(reward)
    |> assets.add(badge_policy, badge_name, 1)
  let tx = Transaction {
    ..claim_tx(attestation_for(payload), outputs, 6_000),
    inputs: [escrow_input_holding(0, escrow_address, holding)],
  }
  call(Claim { payload }, tx)
}

test claim_rejects_keeping_a_token_the_bounty_holds() {
  !claim_of_a_bounty_holding_a_badge([payment(payee_address, reward)])
}

test claim_pays_the_payee_every_token_the_bounty_holds() {
  claim_of_a_bounty_holding_a_badge(
    [
      paying(
        payee_address,
        assets.from_lovelace(reward) |> assets.add(badge_policy, badge_name, 1),
      ),
    ],
  )
}

test claim_may_split_what_it_pays_the_payee_across_outputs() {
  claim_of_a_bounty_holding_a_badge(
    [
      payment(payee_address, reward),
      paying(
        payee_address,
        assets.from_lovelace(2_000_000)
          |> assets.add(badge_policy, badge_name, 1),
      ),
    ],
  )
}

test claim_rejects_missing_feed_reference() fail {
  let payload = base_payload()
  let tx = Transaction {
    ..claim_tx(
      attestation_for(payload),
      [payment(payee_address, reward)],
      6_000,
    ),
    reference_inputs: [feed_input(attestation_for(payload), 0)],
  }
  call(Claim { payload }, tx)
}

fn refund_tx(now: Int, signatories: List<VerificationKeyHash>) -> Transaction {
  Transaction {
    ..transaction.placeholder,
    inputs: [escrow_input(0)],
    outputs: [payment(payee_address, reward)],
    extra_signatories: signatories,
    validity_range: interval.between(now, now + 100),
  }
}

test refund_succeeds_after_deadline() {
  call(Refund, refund_tx(20_000, [funder]))
}

test refund_rejects_before_deadline() {
  !call(Refund, refund_tx(5_000, [funder]))
}

test refund_rejects_unsigned() {
  !call(Refund, refund_tx(20_000, []))
}

test refund_rejects_a_stranger_signing_in_the_funders_place() {
  !call(Refund, refund_tx(20_000, [#"b0b0"]))
}

test refund_accepts_the_funder_among_other_signatories() {
  call(Refund, refund_tx(20_000, [#"b0b0", funder, #"c0c0"]))
}

test refund_rejects_at_the_deadline_itself() {
  !call(Refund, refund_tx(10_000, [funder]))
}

test refund_succeeds_the_moment_after_the_deadline() {
  call(Refund, refund_tx(10_001, [funder]))
}

test refund_needs_a_lower_bound_to_prove_the_deadline_passed() fail {
  let tx = Transaction {
    ..refund_tx(20_000, [funder]),
    validity_range: interval.everything,
  }
  call(Refund, tx)
}

test refund_does_not_depend_on_the_oracle_feed_still_existing() {
  let tx = Transaction { ..refund_tx(20_000, [funder]), reference_inputs: [] }
  call(Refund, tx)
}

test refund_may_send_the_locked_ada_anywhere_the_funder_likes() {
  let tx = Transaction { ..refund_tx(20_000, [funder]), outputs: [] }
  call(Refund, tx)
}

fn vector_bounty() -> BountyDatum {
  BountyDatum {
    funder: #"9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e",
    feed_policy: #"7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874",
    feed_name: "testsuite:acceptance",
    subject: #"1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
    required: "pass",
    deadline: 1767225600000,
    opened_at: 1767135600000,
  }
}

fn vector_claim() -> BountyRedeemer {
  Claim {
    payload: AttestationPayload {
      feed_id: "testsuite:acceptance",
      subject: #"1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
      result: "pass",
      payee: Address {
        payment_credential: VerificationKey(
          #"9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e",
        ),
        stake_credential: Some(
          Inline(
            VerificationKey(
              #"32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc",
            ),
          ),
        ),
      },
      observed_at: 1767139200000,
      nonce: #"0102030405060708",
    },
  }
}

test bounty_datum_wire_format_is_pinned() {
  cbor.serialise(vector_bounty()) == #"d8799f581c9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e581c7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874547465737473756974653a616363657074616e6365541f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c244706173731b0000019b76daa8001b0000019b717d5d80ff"
}

test claim_redeemer_wire_format_is_pinned() {
  cbor.serialise(vector_claim()) == #"d8799fd8799f547465737473756974653a616363657074616e6365541f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c24470617373d8799fd8799f581c9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8effd8799fd8799fd8799f581c32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dcffffffff1b0000019b71b44c00480102030405060708ffff"
}

test refund_redeemer_wire_format_is_pinned() {
  cbor.serialise(Refund) == #"d87a80"
}
