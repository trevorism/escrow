<script setup>
import { ref } from 'vue'
import { prepareRefund, signAndSubmit, reasonFor, explorerUrl } from '../bounties'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' }
})

const bountyTxHash = ref('')
const bountyIndex = ref(0)

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

async function refund() {
  busy.value = true
  error.value = ''
  transactionId.value = ''
  try {
    const unsigned = await prepareRefund({
      network: props.network,
      funderAddress: props.address,
      bountyUtxo: { txHash: bountyTxHash.value.trim(), outputIndex: Number(bountyIndex.value) }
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
    <va-card-title>Take a bounty back</va-card-title>
    <va-card-content>
      <p class="note">
        Only after the deadline, and only by the address that locked it.
      </p>

      <va-input v-model="bountyTxHash" label="Bounty transaction hash" />
      <va-input v-model="bountyIndex" type="number" label="Bounty output index" />

      <va-button class="go" :loading="busy" :disabled="!adapter" @click="refund">Reclaim and sign</va-button>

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
.go { margin-top: 0.5rem; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
