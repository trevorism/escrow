<script setup>
import { onMounted, ref } from 'vue'
import { useMarket } from '../market'
import { availableWallets } from '../wallets'
import { networkFor, reasonFor, shortAddress } from '../bounties'

const emit = defineEmits(['connected'])

const market = useMarket()
const wallets = ref([])
const connecting = ref(null)
const error = ref('')

function rescan() {
  const alreadyFound = new Map(wallets.value.map((wallet) => [wallet.id, wallet]))
  wallets.value = availableWallets().map((found) => alreadyFound.get(found.id) ?? found)
}

onMounted(() => {
  rescan()
  for (const delay of [400, 1200]) setTimeout(rescan, delay)
})

async function connect(wallet) {
  connecting.value = wallet.id
  error.value = ''
  try {
    const session = await wallet.connect()
    if (!session.address) {
      throw new Error(`${wallet.label} did not share an address`)
    }
    const walletNetwork = networkFor(session.mainnet)
    if (walletNetwork !== market.state.network) {
      throw new Error(`${wallet.label} is on ${walletNetwork}. Switch it to ${market.state.network}, then connect again.`)
    }
    const connected = {
      adapter: wallet,
      label: wallet.label,
      address: session.address,
      addresses: session.addresses?.length ? session.addresses : [session.address]
    }
    market.connected(connected)
    emit('connected', connected)
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    connecting.value = null
  }
}
</script>

<template>
  <div class="wallet space-y-3">
    <p v-if="market.state.wallet" class="connected flex flex-wrap items-center gap-2 text-sm text-slate-600">
      <span class="inline-flex h-2 w-2 rounded-full bg-emerald-500"></span>
      {{ market.state.wallet.label }} connected
      <span class="font-mono text-slate-800">{{ shortAddress(market.state.wallet.address) }}</span>
      <button type="button" class="switch text-blue-700 hover:underline" @click="market.forgetWallet()">
        Use another wallet
      </button>
    </p>
    <template v-else-if="wallets.length">
      <p class="prompt text-sm text-slate-600"><slot>Connect a Cardano wallet set to {{ market.state.network }}.</slot></p>
      <div class="flex flex-wrap gap-2">
        <va-button v-for="wallet in wallets" :key="wallet.id" class="choice" preset="secondary"
                   :loading="connecting === wallet.id" @click="connect(wallet)">
          <img v-if="wallet.icon" :src="wallet.icon" alt="" class="mr-2 h-5 w-5" />
          {{ wallet.label }}
        </va-button>
      </div>
    </template>
    <p v-else class="missing text-sm text-slate-600">
      No Cardano wallet found in this browser. Install one that supports CIP-30, such as Lace or Eternl, set it to
      {{ market.state.network }}, then
      <button type="button" class="rescan text-blue-700 hover:underline" @click="rescan">look again</button>.
    </p>
    <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
  </div>
</template>
