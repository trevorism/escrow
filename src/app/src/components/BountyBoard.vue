<script setup>
import { ref, watch } from 'vue'
import WalletConnect from './WalletConnect.vue'
import LockBounty from './LockBounty.vue'
import ClaimBounty from './ClaimBounty.vue'
import RefundBounty from './RefundBounty.vue'
import { fetchScript, reasonFor } from '../bounties'

const session = ref({ adapter: null, address: '', network: '' })
const script = ref(null)
const scriptError = ref('')

async function onConnected(connected) {
  session.value = connected
}

watch(
  () => session.value.network,
  async (network) => {
    script.value = null
    scriptError.value = ''
    if (!network) return
    try {
      script.value = await fetchScript(network)
    } catch (e) {
      scriptError.value = reasonFor(e)
    }
  }
)
</script>

<template>
  <div class="board">
    <wallet-connect @connected="onConnected" />

    <va-card v-if="script" class="panel">
      <va-card-title>Where bounties live</va-card-title>
      <va-card-content>
        <p class="line address"><strong>Address</strong> {{ script.address }}</p>
        <p class="line address"><strong>Validator</strong> {{ script.scriptHash }}</p>
      </va-card-content>
    </va-card>
    <va-alert v-else-if="scriptError" color="danger" border="left" class="panel">{{ scriptError }}</va-alert>

    <template v-if="session.address">
      <lock-bounty v-bind="session" />
      <claim-bounty v-bind="session" />
      <refund-bounty v-bind="session" />
    </template>
  </div>
</template>

<style scoped>
.board { padding-bottom: 3rem; }
.panel { max-width: 720px; margin: 1rem auto; }
.line { margin: 0.25rem 0; }
.address { word-break: break-all; }
</style>
