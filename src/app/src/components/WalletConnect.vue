<script setup>
import { ref, computed, onMounted } from 'vue'
import { availableWallets } from '../wallets'
import { networkFor } from '../bounties'

const emit = defineEmits(['connected'])

const wallets = ref([])
const walletId = ref(null)
const address = ref('')
const network = ref('')
const busy = ref(false)
const error = ref('')

const options = computed(() => wallets.value.map((w) => ({ text: w.label, value: w.id })))
const adapter = computed(() => wallets.value.find((w) => w.id === walletId.value))
const connected = computed(() => Boolean(address.value))

function rescan() {
  if (connected.value) {
    return
  }
  const previous = walletId.value
  const alreadyFound = new Map(wallets.value.map((wallet) => [wallet.id, wallet]))
  wallets.value = availableWallets().map((found) => alreadyFound.get(found.id) ?? found)
  if (!wallets.value.some((wallet) => wallet.id === previous)) {
    walletId.value = wallets.value.length ? wallets.value[0].id : null
  }
}

onMounted(() => {
  rescan()
  for (const delay of [400, 1200]) setTimeout(rescan, delay)
})

async function connect() {
  const connecting = adapter.value
  if (!connecting) return
  busy.value = true
  error.value = ''
  try {
    const session = await connecting.connect()
    if (!session.address) {
      throw new Error('That wallet did not share an address')
    }
    address.value = session.address
    network.value = networkFor(session.mainnet)
    emit('connected', { adapter: connecting, address: address.value, network: network.value })
  } catch (e) {
    error.value = e.message || String(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <va-card class="wallet">
    <va-card-title>Wallet</va-card-title>
    <va-card-content>
      <va-alert v-if="!wallets.length" color="warning" border="left">
        No Cardano wallet found in this browser. Install one that supports CIP-30, then rescan.
        <va-button preset="secondary" size="small" class="rescan" @click="rescan">Rescan</va-button>
      </va-alert>

      <template v-else-if="!connected">
        <va-select v-model="walletId" :options="options" label="Wallet" value-by="value" text-by="text" />
        <va-button class="connect" :loading="busy" @click="connect">Connect</va-button>
      </template>

      <template v-else>
        <p class="line"><strong>Network</strong> {{ network }}</p>
        <p class="line address"><strong>Address</strong> {{ address }}</p>
      </template>

      <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
    </va-card-content>
  </va-card>
</template>

<style scoped>
.wallet { max-width: 720px; margin: 1rem auto; }
.line { margin: 0.25rem 0; }
.address { word-break: break-all; }
.connect, .rescan { margin-top: 0.75rem; }
.problem { margin-top: 0.75rem; }
</style>
