<script setup>
import { ref } from 'vue'
import { prepareClaim, signAndSubmit, reasonFor, explorerUrl } from '../bounties'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' }
})

const bountyTxHash = ref('')
const bountyIndex = ref(0)
const feedTxHash = ref('')
const feedIndex = ref(0)
const payloadJson = ref('')

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

function parsePayload() {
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

async function claim() {
  busy.value = true
  error.value = ''
  transactionId.value = ''
  try {
    const unsigned = await prepareClaim({
      network: props.network,
      claimantAddress: props.address,
      bountyUtxo: { txHash: bountyTxHash.value.trim(), outputIndex: Number(bountyIndex.value) },
      feedUtxo: { txHash: feedTxHash.value.trim(), outputIndex: Number(feedIndex.value) },
      payload: parsePayload()
    })
    const result = await signAndSubmit(props.adapter, props.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    transactionId.value = result.transactionId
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
        Outputs to cover the fee are picked from your address.
      </p>

      <va-input v-model="bountyTxHash" label="Bounty transaction hash" />
      <va-input v-model="bountyIndex" type="number" label="Bounty output index" />
      <va-input v-model="feedTxHash" label="Feed transaction hash" />
      <va-input v-model="feedIndex" type="number" label="Feed output index" />
      <va-input v-model="payloadJson" type="textarea" :min-rows="6" label="Attestation the oracle published (JSON)" />

      <va-button class="go" :loading="busy" :disabled="!adapter" @click="claim">Claim and sign</va-button>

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
.go { margin-top: 0.5rem; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
