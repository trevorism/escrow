<script setup>
import { computed, ref, watch } from 'vue'
import { prepareClaim, prepareRefund, signAndSubmit, reasonFor, explorerUrl, adaOf, workItemIdOf } from '../bounties'
import { sameUtxo } from '../pending'
import WorkClaim from './WorkClaim.vue'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' },
  bounty: { type: Object, default: null }
})

const emit = defineEmits(['settled', 'checked'])

const payloadJson = ref('')
const pastingPayload = ref(false)

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

const reclaiming = computed(() => Boolean(props.bounty?.expired))
const paysForWork = computed(() => Boolean(workItemIdOf(props.bounty)))

watch(
  () => props.bounty,
  (now, before) => {
    if (sameUtxo(now?.utxo, before?.utxo)) {
      return
    }
    error.value = ''
    transactionId.value = ''
  }
)

function parsePayload() {
  if (!pastingPayload.value) {
    return undefined
  }
  let parsed
  try {
    parsed = JSON.parse(payloadJson.value)
  } catch (e) {
    throw new Error('The attestation must be the JSON the oracle published')
  }
  if (!parsed.feedId || !parsed.observedAt) {
    throw new Error('That attestation is missing a feedId or an observedAt')
  }
  return parsed
}

function unsignedFor(bounty) {
  if (reclaiming.value) {
    return prepareRefund({ network: props.network, funderAddress: props.address, bountyUtxo: bounty.utxo })
  }
  return prepareClaim({
    network: props.network,
    claimantAddress: props.address,
    bountyUtxo: bounty.utxo,
    payload: parsePayload()
  })
}

async function settle() {
  busy.value = true
  error.value = ''
  transactionId.value = ''
  try {
    if (!props.bounty) {
      throw new Error('Select a bounty from the list above')
    }
    const unsigned = await unsignedFor(props.bounty)
    const result = await signAndSubmit(props.adapter, props.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    transactionId.value = result.transactionId
    emit('settled', {
      kind: reclaiming.value ? 'refund' : 'claim',
      transactionId: result.transactionId,
      utxo: props.bounty.utxo
    })
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <work-claim v-if="bounty && paysForWork && !reclaiming" :adapter="adapter" :address="address" :network="network"
              :bounty="bounty" @checked="emit('checked', $event)" />
  <va-card v-else-if="bounty" class="panel">
    <va-card-title>{{ reclaiming ? 'Take this bounty back' : 'Claim this bounty' }}</va-card-title>
    <va-card-content>
      <p class="chosen">
        <strong>{{ bounty.feedName }}</strong> · {{ adaOf(bounty.lovelace) }} ADA · pays on {{ bounty.required }}
      </p>

      <p v-if="reclaiming" class="note">
        Its deadline has passed, so no attestation can settle it now and only the address that locked it can
        take the reward back.
      </p>
      <p v-else class="note">
        The reward goes to the payee named in the attestation, not to whoever submits this. The oracle feed is
        found by following the bounty's own token, the attestation is read from the transaction that published
        it, and outputs to cover the fee are picked from your address.
      </p>

      <template v-if="!reclaiming">
        <va-checkbox v-model="pastingPayload" class="fallback" label="Paste the attestation myself" />
        <va-input
          v-if="pastingPayload"
          v-model="payloadJson"
          type="textarea"
          :min-rows="6"
          label="Attestation the oracle published (JSON)"
        />
      </template>

      <va-button class="go" :loading="busy" :disabled="!adapter" @click="settle">
        {{ reclaiming ? 'Reclaim and sign' : 'Claim and sign' }}
      </va-button>

      <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
      <va-alert v-if="transactionId" color="success" border="left" class="done">
        {{ reclaiming ? 'Reclaimed.' : 'Claimed.' }}
        <a :href="explorerUrl(network, transactionId)" target="_blank" rel="noreferrer">{{ transactionId }}</a>
      </va-alert>
    </va-card-content>
  </va-card>
</template>

<style scoped>
.panel { max-width: 720px; margin: 1rem auto; }
.panel :deep(.va-input-wrapper) { margin-bottom: 0.75rem; }
.chosen { margin-bottom: 0.5rem; }
.note { margin-bottom: 1rem; }
.fallback { margin-bottom: 0.75rem; }
.go { margin-top: 0.5rem; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
