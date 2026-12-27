<script setup>
import { ref } from 'vue'
import { prepareRefund, signAndSubmit, reasonFor, explorerUrl } from '../bounties'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' },
  bounty: { type: Object, default: null }
})

const emit = defineEmits(['refunded'])

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

function chosenBounty() {
  if (!props.bounty) {
    throw new Error('Select the bounty you are reclaiming from the list above')
  }
  if (!props.bounty.expired) {
    throw new Error('That bounty has not reached its deadline yet, so the validator would reject a refund')
  }
  return props.bounty.utxo
}

async function refund() {
  busy.value = true
  error.value = ''
  transactionId.value = ''
  try {
    const bountyUtxo = chosenBounty()
    const unsigned = await prepareRefund({
      network: props.network,
      funderAddress: props.address,
      bountyUtxo
    })
    const result = await signAndSubmit(props.adapter, props.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    transactionId.value = result.transactionId
    emit('refunded')
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <va-card class="panel">
    <va-card-title>Take a bounty back</va-card-title>
    <va-card-content>
      <p class="note">
        Only after the deadline, and only by the address that locked it.
      </p>

      <p v-if="bounty" class="chosen">
        Reclaiming <strong>{{ bounty.feedName }}</strong>,
        worth {{ Number(bounty.lovelace) / 1000000 }} ADA.
        <span v-if="!bounty.expired">Its deadline has not passed yet.</span>
      </p>
      <p v-else class="chosen">Select the bounty you are reclaiming from the list above.</p>

      <va-button class="go" :loading="busy" :disabled="!adapter || !bounty" @click="refund">Reclaim and sign</va-button>

      <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
      <va-alert v-if="transactionId" color="success" border="left" class="done">
        Reclaimed.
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
.go { margin-top: 0.5rem; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
