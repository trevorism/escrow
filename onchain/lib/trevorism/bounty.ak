use aiken/cbor
use aiken/crypto.{VerificationKeyHash, blake2b_256}
use aiken/interval.{Finite, Interval}
use cardano/address.{Address}
use cardano/assets.{AssetName, PolicyId}

pub type AttestationDatum {
  feed_id: ByteArray,
  subject: ByteArray,
  claim_hash: ByteArray,
  observed_at: Int,
  sequence: Int,
}

pub type AttestationPayload {
  feed_id: ByteArray,
  subject: ByteArray,
  result: ByteArray,
  payee: Address,
  observed_at: Int,
  nonce: ByteArray,
}

pub type BountyDatum {
  funder: VerificationKeyHash,
  feed_policy: PolicyId,
  feed_name: AssetName,
  subject: ByteArray,
  required: ByteArray,
  deadline: Int,
  max_staleness: Int,
}

pub type BountyRedeemer {
  Claim { payload: AttestationPayload }
  Refund
}

pub fn latest_time(range: Interval) -> Int {
  expect Finite(upper) = range.upper_bound.bound_type
  upper
}

pub fn earliest_time(range: Interval) -> Int {
  expect Finite(lower) = range.lower_bound.bound_type
  lower
}

pub fn payload_matches(
  payload: AttestationPayload,
  attestation: AttestationDatum,
) -> Bool {
  and {
    blake2b_256(cbor.serialise(payload)) == attestation.claim_hash,
    payload.feed_id == attestation.feed_id,
    payload.subject == attestation.subject,
    payload.observed_at == attestation.observed_at,
  }
}

pub fn satisfies(payload: AttestationPayload, bounty: BountyDatum) -> Bool {
  and {
    payload.feed_id == bounty.feed_name,
    payload.subject == bounty.subject,
    payload.result == bounty.required,
  }
}
