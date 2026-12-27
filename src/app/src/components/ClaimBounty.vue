<script setup>
import { ref } from 'vue'
import { prepareClaim, signAndSubmit, reasonFor, explorerUrl } from '../bounties'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' },
  bounty: { type: Object, default: null }
})

const emit = defineEmits(['claimed'])

const payloadJson = ref('')
const pastingPayload = ref(false)

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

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

function chosenBounty() {
  if (!props.bounty) {
    throw new Error('Select the bounty you are claiming from the list above')
  }
  return props.bounty.utxo
}

async function claim() {
  busy.value = true
  error.value = ''
  transactionId.value = ''
  try {
    const bountyUtxo = chosenBounty()
    const unsigned = await prepareClaim({
      network: props.network,
      claimantAddress: props.address,
      bountyUtxo,
      payload: parsePayload()
    })
    const result = await signAndSubmit(props.adapter, props.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    transactionId.value = result.transactionId
    emit('claimed')
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <va-card class="panel">
    <va-card-title>Claim a bounty</va-card-title>
    <va-card-content>
      <p class="note">
        The reward goes to the payee named in the attestation, not to whoever submits this.
        The oracle feed is found by following the bounty's own token, the attestation is read
        from the transaction that published it, and outputs to cover the fee are picked from
        your address.
      </p>

      <p v-if="bounty" class="chosen">
        Claiming <strong>{{ bounty.feedName }}</strong> for {{ bounty.required }},
        worth {{ Number(bounty.lovelace) / 1000000 }} ADA.
      </p>
      <p v-else class="chosen">Select the bounty you are claiming from the list above.</p>

      <va-checkbox v-model="pastingPayload" class="fallback" label="Paste the attestation myself" />
      <va-input
        v-if="pastingPayload"
        v-model="payloadJson"
        type="textarea"
        :min-rows="6"
        label="Attestation the oracle published (JSON)"
      />

      <va-button class="go" :loading="busy" :disabled="!adapter || !bounty" @click="claim">Claim and sign</va-button>

      <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
      <va-alert v-if="transactionId" color="success" border="left" class="done">
        Claimed.
        <a :href="explorerUrl(network, transactionId)" target="_blank" rel="noreferrer">{{ transactionId }}</a>
      </va-alert>
    </va-card-content>
  </va-card>
</template>

<style scoped>
.panel { max-width: 720px; margin: 1rem auto; }
.panel :deep(.va-input-wrapper) { margin-bottom: 0.75rem; }
.note { margin-bottom: 1rem; }
.chosen { margin-bottom: 0.75rem; }
.fallback { margin-bottom: 0.75rem; }
.go { margin-top: 0.5rem; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
