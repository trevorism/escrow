<script setup>
import { ref, watch } from 'vue'
import WalletConnect from './WalletConnect.vue'
import OpenBounties from './OpenBounties.vue'
import LockBounty from './LockBounty.vue'
import BountyAction from './BountyAction.vue'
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

    <va-alert v-if="scriptError" color="danger" border="left" class="panel">{{ scriptError }}</va-alert>

    <template v-if="session.address">
      <open-bounties :bounties="bounties" :selected="selected" :loading="loading" :error="listError"
                     @select="select" @refresh="loadBounties" />

      <bounty-action v-bind="session" :bounty="selected" @settled="loadBounties" />

      <lock-bounty v-bind="session" @locked="loadBounties" />
    </template>

    <p v-if="script" class="where">
      Bounties live at <span class="address">{{ script.address }}</span>,
      validator <span class="address">{{ script.scriptHash }}</span>
    </p>
  </div>
</template>

<style scoped>
.board { padding-bottom: 3rem; }
.panel { max-width: 720px; margin: 1rem auto; }
.where {
  max-width: 960px;
  margin: 2rem auto 0;
  font-size: 0.8rem;
  line-height: 1.6;
  color: #777;
  text-align: center;
}
.address { font-family: monospace; word-break: break-all; }
</style>
