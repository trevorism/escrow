<script setup>
import { ref, watch } from 'vue'
import WalletConnect from './WalletConnect.vue'
import OpenBounties from './OpenBounties.vue'
import LockBounty from './LockBounty.vue'
import ClaimBounty from './ClaimBounty.vue'
import RefundBounty from './RefundBounty.vue'
import { fetchScript, fetchOpenBounties, reasonFor } from '../bounties'

const session = ref({ adapter: null, address: '', network: '' })
const script = ref(null)
const scriptError = ref('')

const bounties = ref([])
const selected = ref(null)
const loading = ref(false)
const listError = ref('')

async function onConnected(connected) {
  session.value = connected
}

function select(bounty) {
  selected.value = bounty
}

function sameUtxo(one, other) {
  return one?.utxo?.txHash === other?.utxo?.txHash && one?.utxo?.outputIndex === other?.utxo?.outputIndex
}

async function loadBounties() {
  const network = session.value.network
  if (!network) return
  loading.value = true
  listError.value = ''
  try {
    bounties.value = await fetchOpenBounties(network)
    selected.value = bounties.value.find((bounty) => sameUtxo(bounty, selected.value)) ?? null
  } catch (e) {
    listError.value = reasonFor(e)
    bounties.value = []
  } finally {
    loading.value = false
  }
}

watch(
  () => session.value.network,
  async (network) => {
    script.value = null
    scriptError.value = ''
    bounties.value = []
    selected.value = null
    if (!network) return
    try {
      script.value = await fetchScript(network)
    } catch (e) {
      scriptError.value = reasonFor(e)
    }
    await loadBounties()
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
      <open-bounties :bounties="bounties" :selected="selected" :loading="loading" :error="listError"
                     @select="select" @refresh="loadBounties" />

      <lock-bounty v-bind="session" @locked="loadBounties" />
      <claim-bounty v-bind="session" :bounty="selected" @claimed="loadBounties" />
      <refund-bounty v-bind="session" :bounty="selected" @refunded="loadBounties" />
    </template>
  </div>
</template>

<style scoped>
.board { padding-bottom: 3rem; }
.panel { max-width: 720px; margin: 1rem auto; }
.line { margin: 0.25rem 0; }
.address { word-break: break-all; }
</style>
